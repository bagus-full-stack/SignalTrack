package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.alerts.AlertPolicy
import dev.assami.signaltrack.core.alerts.presenceConfigFor
import dev.assami.signaltrack.core.identity.Fingerprint
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.presence.PresenceConfig
import dev.assami.signaltrack.core.presence.PresenceEvent
import dev.assami.signaltrack.core.presence.PresenceSnapshot
import dev.assami.signaltrack.core.presence.PresenceState
import dev.assami.signaltrack.core.presence.PresenceStateMachine
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.RetentionPolicy
import dev.assami.signaltrack.core.scan.ScanRegistry
import dev.assami.signaltrack.core.scan.ScannedDevice
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.core.signal.FilterSettings
import dev.assami.signaltrack.core.signal.ProximityThresholds
import dev.assami.signaltrack.core.stats.SamplingGate
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.MinuteRecord
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.platform.BleScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.store.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlin.time.Instant

/** État affiché pour un appareil suivi. */
data class LiveDevice(
    val record: TrackedDeviceRecord,
    val presence: PresenceState,
    val proximity: ProximityLevel,
    val rssi: Int?,
    val smoothedRssi: Double?,
    val lastSeenMs: Long?,
    val batteryPercent: Int? = null,
) {
    val inRange: Boolean get() = presence == PresenceState.PRESENT || presence == PresenceState.WEAK
}

data class TrackingState(
    val scanning: Boolean = false,
    val radio: RadioState = RadioState.ON,
    val nearby: List<ScannedDevice> = emptyList(),
    val tracked: List<LiveDevice> = emptyList(),
    val filter: DeviceFilter = DeviceFilter(),
    val order: SortOrder = SortOrder.SIGNAL,
    val demo: Boolean = false,
)

/** Reçoit chaque annonce (détection d'appareil inconnu, sentinelle). */
fun interface AdvertisementListener {
    suspend fun onAdvertisement(ad: Advertisement)
}

/** Reçoit les changements de présence des appareils suivis (sentinelle → serveur). */
interface PresenceListener {
    suspend fun onPresenceEvent(
        device: TrackedDeviceRecord,
        event: PresenceEvent,
    )

    suspend fun onSeen(
        device: TrackedDeviceRecord,
        smoothedRssi: Double,
        proximity: ProximityLevel,
        atMs: Long,
    )
}

/**
 * Moteur de suivi : scan, lissage, proximité, présence, alertes locales, journal,
 * mesures (1 par seconde au plus par appareil) et agrégats minute.
 */
class TrackingEngine(
    private val repo: Repository,
    private val clock: Clock,
    private val notifier: Notifier,
    private val alertPolicy: AlertPolicy = AlertPolicy(),
) {
    private val store get() = repo.store
    private val mutex = Mutex()
    private val _state = MutableStateFlow(TrackingState())
    val state: StateFlow<TrackingState> = _state.asStateFlow()

    private var settings = UserSettings()
    private var registry = ScanRegistry(FilterSettings()) { pid -> thresholdsFor(pid, settings) }
    private val machines = HashMap<String, PresenceStateMachine>()
    private val live = HashMap<String, LiveDevice>()
    private val gate = SamplingGate(1_000)
    private val buffer = mutableListOf<Measurement>()
    private val minutes = HashMap<String, MinuteAccumulator>()
    private var lastFlushMs = 0L
    private var lastPurgeMs = 0L
    private var trackedById = emptyMap<String, TrackedDeviceRecord>()
    private var trackedByPlatformId = emptyMap<String, TrackedDeviceRecord>()

    val advertisementListeners = mutableListOf<AdvertisementListener>()
    val presenceListeners = mutableListOf<PresenceListener>()

    private var scanJob: Job? = null
    private var tickJob: Job? = null

    /** Recharge réglages, appareils suivis et règles (appelé au démarrage et à chaque changement). */
    @Suppress("ComplexCondition")
    suspend fun reload() =
        mutex.withLock {
            val s = store.settings()
            if (s.filterKind != settings.filterKind || s.filterWindow != settings.filterWindow || s.rssiAtOneMeter != settings.rssiAtOneMeter ||
                s.outOfRangeSeconds != settings.outOfRangeSeconds ||
                s.veryCloseOffset != settings.veryCloseOffset || s.closeOffset != settings.closeOffset
            ) {
                registry =
                    ScanRegistry(
                        FilterSettings(kind = s.filterKind, window = s.filterWindow),
                        outOfRangeAfterMs = s.outOfRangeSeconds * 1_000L,
                    ) { pid -> thresholdsFor(pid, settings) }
            }
            settings = s
            alertPolicy.quietHours = s.quietHours
            alertPolicy.discreet = s.discreetNotifications
            // Les heures calmes sont saisies en heure locale.
            alertPolicy.utcOffsetMinutes = TimeZone
                .currentSystemDefault()
                .offsetAt(Instant.fromEpochMilliseconds(clock.nowMs()))
                .totalSeconds / 60
            val devices = store.trackedDevices()
            trackedById = devices.associateBy { it.id }
            trackedByPlatformId = devices.filter { it.platformId != null }.associateBy { it.platformId!! }
            machines.keys.retainAll(trackedById.keys)
            live.keys.retainAll(trackedById.keys)
            for (d in devices) {
                val config = presenceConfigFor(repo.rulesFor(d.id), PresenceConfig(lossDelayMs = s.lossDelaySeconds * 1000L))
                val machine = machines.getOrPut(d.id) { restored(d, config) }
                machine.updateConfig(config)
                live[d.id] = live[d.id]?.copy(record = d) ?: LiveDevice(
                    record = d,
                    presence = machine.state,
                    proximity = ProximityLevel.OUT_OF_RANGE,
                    rssi = d.lastRssi,
                    smoothedRssi = null,
                    lastSeenMs = d.lastSeenMs,
                )
            }
            publishLocked()
        }

    /** Un appareil perdu le reste après un redémarrage : son retour est noté, sa perte n'est pas répétée. */
    private suspend fun restored(
        device: TrackedDeviceRecord,
        config: PresenceConfig,
    ): PresenceStateMachine {
        val machine = PresenceStateMachine(config)
        val last =
            store
                .journal()
                .filter { it.deviceId == device.id && (it.type == JournalType.LOST || it.type == JournalType.RECOVERED) }
                .maxByOrNull { it.occurredMs }
        if (last?.type == JournalType.LOST) {
            machine.restore(PresenceSnapshot(PresenceState.LOST, device.lastSeenMs, last.occurredMs, null, last.occurredMs))
        }
        return machine
    }

    private fun thresholdsFor(
        platformId: String,
        s: UserSettings,
    ): ProximityThresholds {
        val calibrated = trackedByPlatformId[platformId]?.rssiAtOneMeter
        return ProximityThresholds(rssiAtOneMeter = calibrated ?: s.rssiAtOneMeter, veryCloseOffset = s.veryCloseOffset, closeOffset = s.closeOffset)
    }

    fun start(
        scope: CoroutineScope,
        scanner: BleScanner,
        demo: Boolean = false,
    ) {
        stop()
        _state.update { it.copy(scanning = true, demo = demo) }
        scanJob =
            scope.launch {
                launch { scanner.radioState.collect { r -> _state.update { it.copy(radio = r) } } }
                scan(scanner)
            }
        tickJob =
            scope.launch {
                var last = 0L
                while (isActive) {
                    val now = clock.nowMs()
                    // Démarrage, ou processus gelé par le système : les annonces en attente n'ont pas encore été lues.
                    if (now - last > SUSPENDED_AFTER_MS) mutex.withLock { machines.values.forEach { it.resume(now) } }
                    last = now
                    delay(1_000)
                    val after = clock.nowMs()
                    if (after - last > SUSPENDED_AFTER_MS) continue
                    onTick(after)
                }
            }
    }

    /** NF-04 : en mode économe, le scan tourne 5 s sur 10. */
    private suspend fun scan(scanner: BleScanner) {
        store
            .observeSettings()
            .map { it.economyScan }
            .distinctUntilChanged()
            .collectLatest { economy ->
                if (!economy) {
                    scanner.advertisements().collect { onAdvertisement(it) }
                } else {
                    while (true) {
                        withTimeoutOrNull(ECONOMY_SCAN_MS) { scanner.advertisements().collect { onAdvertisement(it) } }
                        delay(ECONOMY_SCAN_MS)
                    }
                }
            }
    }

    fun stop() {
        scanJob?.cancel()
        tickJob?.cancel()
        scanJob = null
        tickJob = null
        _state.update { it.copy(scanning = false) }
    }

    fun setFilter(
        filter: DeviceFilter,
        order: SortOrder,
    ) {
        _state.update { it.copy(filter = filter, order = order, nearby = registry.list(filter, order)) }
    }

    suspend fun onAdvertisement(ad: Advertisement) {
        val events = mutableListOf<Pair<TrackedDeviceRecord, PresenceEvent>>()
        val seen = mutableListOf<Triple<TrackedDeviceRecord, Double, ProximityLevel>>()
        mutex.withLock {
            val scanned = registry.onAdvertisement(ad)
            val tracked = trackedByPlatformId[ad.platformId]
            if (tracked != null) {
                val machine = machines.getOrPut(tracked.id) { PresenceStateMachine() }
                machine.onSample(scanned.smoothedRssi, ad.timestampMs).forEach { events += tracked to it }
                live[tracked.id] =
                    (live[tracked.id] ?: LiveDevice(tracked, PresenceState.UNKNOWN, ProximityLevel.FAR, null, null, null)).copy(
                        presence = machine.state,
                        proximity = scanned.proximity,
                        rssi = ad.rssi,
                        smoothedRssi = scanned.smoothedRssi,
                        lastSeenMs = ad.timestampMs,
                    )
                if (gate.accept(tracked.id, ad.timestampMs)) {
                    buffer += Measurement(tracked.id, ad.timestampMs, ad.rssi, scanned.smoothedRssi)
                    minutes.getOrPut(tracked.id) { MinuteAccumulator(tracked.id) }.add(ad.timestampMs, ad.rssi)?.let { pendingMinutes += it }
                    seen += Triple(tracked, scanned.smoothedRssi, scanned.proximity)
                }
            }
            // Des dizaines d'annonces par seconde : l'écran n'est rafraîchi que toutes les 500 ms (et à chaque tick).
            if (ad.timestampMs - lastPublishMs >= PUBLISH_EVERY_MS) {
                lastPublishMs = ad.timestampMs
                _state.update { it.copy(nearby = registry.list(it.filter, it.order)) }
                publishLocked()
            }
        }
        for (l in advertisementListeners) l.onAdvertisement(ad)
        for ((d, rssi, prox) in seen) {
            store.updateLastSeen(d.id, ad.timestampMs, ad.rssi)
            for (l in presenceListeners) l.onSeen(d, rssi, prox, ad.timestampMs)
        }
        for ((d, e) in events) handleEvent(d, e)
    }

    private val pendingMinutes = mutableListOf<MinuteRecord>()
    private var lastPublishMs = 0L

    suspend fun onTick(nowMs: Long) {
        val events = mutableListOf<Pair<TrackedDeviceRecord, PresenceEvent>>()
        val toFlush: List<Measurement>
        val minuteRecords: List<MinuteRecord>
        mutex.withLock {
            registry.onTick(nowMs)
            for ((id, machine) in machines) {
                val d = trackedById[id] ?: continue
                machine.onTick(nowMs).forEach { events += d to it }
                live[id]?.let { l ->
                    val scanned = d.platformId?.let { registry.get(it) }
                    live[id] =
                        l.copy(
                            presence = machine.state,
                            proximity = if (scanned?.inRange == true) scanned.proximity else ProximityLevel.OUT_OF_RANGE,
                        )
                }
            }
            // Minutes terminées depuis plus de 5 s : on les clôt même sans nouvelle annonce.
            for (acc in minutes.values) acc.closeIfOlder(nowMs)?.let { pendingMinutes += it }
            val due = buffer.size >= 30 || (buffer.isNotEmpty() && nowMs - lastFlushMs >= 10_000)
            toFlush =
                if (due) {
                    buffer.toList().also {
                        buffer.clear()
                        lastFlushMs = nowMs
                    }
                } else {
                    emptyList()
                }
            minuteRecords = pendingMinutes.toList().also { pendingMinutes.clear() }
            _state.update { it.copy(nearby = registry.list(it.filter, it.order)) }
            publishLocked()
        }
        if (toFlush.isNotEmpty()) store.insertMeasurements(toFlush)
        if (minuteRecords.isNotEmpty()) store.upsertMinutes(minuteRecords)
        if (nowMs - lastPurgeMs >= PURGE_EVERY_MS) {
            lastPurgeMs = nowMs
            store.purgeBefore(RetentionPolicy(settings.retentionDays).cutoffMs(nowMs))
        }
        for ((d, e) in events) handleEvent(d, e)
    }

    /** Vide les tampons (passage en arrière-plan, arrêt du service). */
    suspend fun flush() {
        val items = mutex.withLock { buffer.toList().also { buffer.clear() } }
        if (items.isNotEmpty()) store.insertMeasurements(items)
    }

    private suspend fun handleEvent(
        device: TrackedDeviceRecord,
        event: PresenceEvent,
    ) {
        val type =
            when (event) {
                is PresenceEvent.ThresholdCrossed -> JournalType.THRESHOLD_CROSSED
                is PresenceEvent.Lost -> JournalType.LOST
                is PresenceEvent.Recovered -> JournalType.RECOVERED
            }
        val detail =
            when (event) {
                is PresenceEvent.ThresholdCrossed -> mapOf("rssi" to event.rssi.toInt().toString(), "threshold" to event.thresholdDbm.toString())
                is PresenceEvent.Lost -> mapOf("last_seen" to event.lastSeenMs.toString())
                is PresenceEvent.Recovered -> mapOf("lost_for_s" to (event.lostForMs / 1000).toString())
            }
        repo.log(type, device.id, event.timestampMs, detail)
        val hasRule = repo.rulesFor(device.id).any { it.enabled }
        if (hasRule) alertPolicy.toNotification(device.id, device.displayName, event)?.let { notifier.show(it) }
        for (l in presenceListeners) l.onPresenceEvent(device, event)
    }

    /** Commence le suivi d'un appareil vu dans le scan. */
    suspend fun track(
        device: ScannedDevice,
        name: String?,
    ): TrackedDeviceRecord {
        val ad =
            Advertisement(
                device.platformId,
                device.name,
                device.rssi,
                device.lastSeenMs,
                serviceUuids = device.serviceUuids,
                manufacturerId = device.manufacturerId,
            )
        val salt = ensureSalt()
        val record = repo.track(device.platformId, device.name, name, Fingerprint.of(ad, salt))
        reload()
        return record
    }

    private suspend fun ensureSalt(): String {
        settings.fingerprintSalt?.let { return it }
        val existing = store.settings().fingerprintSalt
        if (existing != null) return existing
        val salt =
            Fingerprint
                .localObservation(
                    Advertisement("salt", null, 0, clock.nowMs()),
                    clock.nowMs().toString() + trackedById.size,
                ).take(32)
        repo.updateSettings { it.copy(fingerprintSalt = salt) }
        return salt
    }

    fun liveDevice(id: String): LiveDevice? = live[id]

    private fun publishLocked() {
        val list = live.values.sortedWith(compareBy<LiveDevice> { !it.inRange }.thenBy { it.record.displayName.lowercase() })
        _state.update { it.copy(tracked = list) }
    }

    companion object {
        const val PURGE_EVERY_MS = 3_600_000L
        const val ECONOMY_SCAN_MS = 5_000L
        private const val PUBLISH_EVERY_MS = 500L
        private const val SUSPENDED_AFTER_MS = 5_000L
    }
}

/** Agrégat minute en cours pour un appareil (F-ANA-02, données envoyées au serveur). */
internal class MinuteAccumulator(
    private val deviceId: String,
) {
    private var minute = -1L
    private var sum = 0L
    private var count = 0
    private var min = Int.MAX_VALUE
    private var max = Int.MIN_VALUE

    /** Ajoute une mesure ; renvoie la minute précédente si elle vient de se terminer. */
    fun add(
        timestampMs: Long,
        rssi: Int,
    ): MinuteRecord? {
        val m = timestampMs - timestampMs.mod(60_000L)
        val closed = if (minute >= 0 && m != minute) close() else null
        if (minute != m) {
            minute = m
            sum = 0
            count = 0
            min = Int.MAX_VALUE
            max = Int.MIN_VALUE
        }
        sum += rssi
        count++
        if (rssi < min) min = rssi
        if (rssi > max) max = rssi
        return closed
    }

    fun closeIfOlder(nowMs: Long): MinuteRecord? = if (minute >= 0 && count > 0 && nowMs >= minute + 65_000) close().also { minute = -1 } else null

    private fun close(): MinuteRecord? {
        if (count == 0) return null
        val r = MinuteRecord(deviceId, minute, sum.toDouble() / count, min, max, count)
        count = 0
        return r
    }
}
