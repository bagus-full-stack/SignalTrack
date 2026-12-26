package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.presence.PresenceEvent
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.sentinel.IosSentinelConditions
import dev.assami.signaltrack.core.sentinel.LowBatteryEpisode
import dev.assami.signaltrack.core.sentinel.SentinelHealth
import dev.assami.signaltrack.core.sentinel.SentinelHealthConfig
import dev.assami.signaltrack.core.sentinel.SentinelStatus
import dev.assami.signaltrack.core.sentinel.isWithinHours
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.DeviceInfo
import dev.assami.signaltrack.shared.remote.BackendException
import dev.assami.signaltrack.shared.remote.RemoteSync
import dev.assami.signaltrack.shared.remote.ServerApi
import dev.assami.signaltrack.shared.store.Repository
import dev.assami.signaltrack.shared.sync.Codecs
import dev.assami.signaltrack.shared.util.IsoTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant

/** Événement en attente d'envoi (le téléphone peut être hors ligne au moment de la perte). */
data class PendingEvent(
    val key: String,
    val trackedId: String?,
    val type: String,
    val occurredMs: Long,
)

data class SentinelState(
    val enabled: Boolean = false,
    val room: String? = null,
    val lastHeartbeatMs: Long? = null,
    val pendingEvents: Int = 0,
    val lastError: String? = null,
    val iosConditions: IosSentinelConditions? = null,
)

/**
 * Mode sentinelle (F-SEN) : ce téléphone surveille et prévient les autres téléphones du compte
 * par le serveur. Les événements portent une clé d'idempotence ; une perte vue par une autre
 * sentinelle est ignorée par le serveur (F-ROM-05).
 */
class SentinelCoordinator(
    private val repo: Repository,
    private val api: ServerApi,
    private val remote: RemoteSync,
    private val clock: Clock,
    private val info: DeviceInfo,
    private val signedIn: () -> Boolean,
    private val healthConfig: SentinelHealthConfig = SentinelHealthConfig(),
    /** Envoi hors du traitement des annonces Bluetooth : un réseau lent ne doit pas le retarder. */
    private val inBackground: suspend (suspend () -> Unit) -> Unit = { it() },
) : PresenceListener {
    /** Un seul envoi à la fois ; [mutex] reste libre pendant les requêtes. */
    private val sending = Mutex()
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(SentinelState())
    val state: StateFlow<SentinelState> = _state.asStateFlow()
    private var device: AppDeviceRecord? = null
    private val lastSightingSent = HashMap<String, Long>()
    private val pendingSightings = LinkedHashMap<String, SightingRecord>()
    private val battery = LowBatteryEpisode(healthConfig.lowBatteryPercent)

    suspend fun bind(device: AppDeviceRecord) {
        this.device = device
        _state.value = _state.value.copy(enabled = device.role == DeviceRole.SENTINEL, room = device.room, pendingEvents = pending().size)
    }

    val isSentinel: Boolean get() = device?.role == DeviceRole.SENTINEL

    fun updateIosConditions(conditions: IosSentinelConditions?) {
        _state.value = _state.value.copy(iosConditions = conditions)
    }

    override suspend fun onPresenceEvent(
        device: TrackedDeviceRecord,
        event: PresenceEvent,
    ) {
        val me = this.device ?: return
        if (me.role != DeviceRole.SENTINEL || suspended(event.timestampMs)) return
        val type =
            when (event) {
                is PresenceEvent.Lost -> "lost"
                is PresenceEvent.Recovered -> "recovered"
                is PresenceEvent.ThresholdCrossed -> "threshold_crossed"
            }
        enqueue(PendingEvent("${me.id}:${device.id}:$type:${event.timestampMs}", device.id, type, event.timestampMs))
        inBackground(::flushEvents)
    }

    override suspend fun onSeen(
        device: TrackedDeviceRecord,
        smoothedRssi: Double,
        proximity: ProximityLevel,
        atMs: Long,
    ) {
        val me = this.device ?: return
        if (me.role != DeviceRole.SENTINEL) return
        val last = lastSightingSent[device.id]
        if (last != null && atMs - last < SIGHTING_EVERY_MS) return
        lastSightingSent[device.id] = atMs
        val record = SightingRecord(device.id, me.id, atMs, smoothedRssi + me.roomOffsetDb, proximity.order)
        repo.store.upsertSighting(record)
        mutex.withLock { pendingSightings[device.id] = record }
    }

    private suspend fun suspended(atMs: Long): Boolean {
        val s = repo.store.settings()
        val from = s.suspendFromHour ?: return false
        val to = s.suspendToHour ?: return false
        return isWithinHours(Instant.fromEpochMilliseconds(atMs).toLocalDateTime(TimeZone.currentSystemDefault()).hour, from, to)
    }

    /** Appelé chaque minute par le service de fond. */
    suspend fun onMinute() {
        val me = device ?: return
        if (me.role != DeviceRole.SENTINEL || !signedIn()) return
        val now = clock.nowMs()
        val percent = info.batteryPercent()
        val charging = info.isCharging() ?: false
        if (percent != null && battery.update(percent, charging)) {
            repo.log(JournalType.LOW_BATTERY, null, now, mapOf("battery" to percent.toString()))
            enqueue(PendingEvent("${me.id}:battery:${now / 60_000}", null, "low_battery", now))
        }
        val health = healthConfig.copy(heartbeatIntervalMs = repo.store.settings().heartbeatMinutes * 60_000L)
        if (SentinelHealth.heartbeatDue(_state.value.lastHeartbeatMs, now, health)) {
            runCatching { api.heartbeat(me.id, percent, info.isCharging(), info.appVersion) }
                .onSuccess { _state.value = _state.value.copy(lastHeartbeatMs = now, lastError = null) }
                .onFailure { _state.value = _state.value.copy(lastError = it.message) }
        }
        flushEvents()
        flushSightings()
    }

    /** Signale un événement de ligne (autorisé pour tout téléphone du compte). */
    suspend fun reportLine(
        outage: Boolean,
        atMs: Long,
    ) {
        val me = device ?: return
        if (!signedIn()) return
        val type = if (outage) "line_outage" else "line_restored"
        enqueue(PendingEvent("${me.id}:line:$type:${atMs / 1000}", null, type, atMs))
        inBackground(::flushEvents)
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun flushEvents() {
        val me = device ?: return
        if (!signedIn()) return
        sending.withLock {
            val done = mutableSetOf<String>()
            for (e in mutex.withLock { pending() }) {
                try {
                    api.sentinelEvent(e.key, me.id, e.trackedId, e.type, IsoTime.format(e.occurredMs))
                    done += e.key
                } catch (ex: BackendException) {
                    // Erreur définitive (appareil supprimé, plus sentinelle) : l'événement est abandonné.
                    if (!ex.retryable) done += e.key
                    _state.value = _state.value.copy(lastError = ex.message)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    _state.value = _state.value.copy(lastError = ex.message)
                }
            }
            // Les événements ajoutés pendant l'envoi restent dans la file.
            mutex.withLock { save(pending().filterNot { it.key in done }) }
        }
    }

    private suspend fun flushSightings() {
        val batch = mutex.withLock { pendingSightings.values.toList().also { pendingSightings.clear() } }
        if (batch.isEmpty()) return
        runCatching {
            remote.upsert(Codecs.DEVICE_SIGHTING, JsonArray(batch.map(Codecs::encodeSighting)), "tracked_device_id,sentinel_device_id")
        }.onFailure { mutex.withLock { batch.forEach { s -> pendingSightings.getOrPut(s.deviceId) { s } } } }
    }

    fun statusOf(
        other: AppDeviceRecord,
        nowMs: Long,
    ): SentinelStatus = SentinelHealth.status(other.lastHeartbeatMs, nowMs, healthConfig)

    // --- persistance de la file d'événements ---------------------------------------------------
    private suspend fun enqueue(e: PendingEvent) =
        mutex.withLock {
            val list = pending()
            if (list.none { it.key == e.key }) save((list + e).takeLast(MAX_PENDING))
        }

    private suspend fun pending(): List<PendingEvent> {
        val raw = repo.store.meta(META_PENDING) ?: return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray.map {
                val o = it.jsonObject
                PendingEvent(
                    o["k"]!!.jsonPrimitive.content,
                    o["d"]?.jsonPrimitive?.content?.takeIf { s -> s != "null" },
                    o["t"]!!.jsonPrimitive.content,
                    o["at"]!!.jsonPrimitive.content.toLong(),
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun save(list: List<PendingEvent>) {
        val arr =
            JsonArray(
                list.map { e ->
                    buildJsonObject {
                        put("k", e.key)
                        put("d", e.trackedId)
                        put("t", e.type)
                        put("at", e.occurredMs.toString())
                    } as JsonObject
                },
            )
        repo.store.putMeta(META_PENDING, if (list.isEmpty()) null else arr.toString())
        _state.value = _state.value.copy(pendingEvents = list.size)
    }

    companion object {
        const val SIGHTING_EVERY_MS = 30_000L
        const val MAX_PENDING = 200
        const val META_PENDING = "sentinel_pending_events"
    }
}
