package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.line.NetworkType
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.model.PlatformCapabilities
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.shared.platform.BleScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.DeviceInfo
import dev.assami.signaltrack.shared.platform.IdGenerator
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.platform.WifiProvider
import dev.assami.signaltrack.shared.remote.BackendException
import dev.assami.signaltrack.shared.remote.RemoteSync
import dev.assami.signaltrack.shared.remote.ServerApi
import dev.assami.signaltrack.shared.remote.ShareLinkResult
import dev.assami.signaltrack.shared.remote.VersionPolicy
import dev.assami.signaltrack.shared.sync.Codecs.str
import dev.assami.signaltrack.shared.util.IsoTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

const val T0 = 1_797_638_400_000L // 2026-12-19T00:00:00Z

class FakeClock(
    var now: Long = T0,
) : Clock {
    override fun nowMs() = now

    override fun minuteOfDay(epochMs: Long) = ((epochMs / 60_000) % 1440).toInt()

    fun advance(ms: Long) {
        now += ms
    }
}

class SeqIds(
    private val prefix: String = "00000000-0000-4000-8000-",
) : IdGenerator {
    private var n = 0

    override fun uuid() = prefix + (++n).toString().padStart(12, '0')
}

class RecordingNotifier : Notifier {
    val shown = mutableListOf<AlertNotification>()

    override fun show(notification: AlertNotification) {
        shown += notification
    }

    override fun canNotify() = true
}

class FakeInfo(
    var battery: Int? = 80,
    var charging: Boolean? = true,
) : DeviceInfo {
    override val platform = Platform.ANDROID
    override val appVersion = "1.0.0"
    override val language = "fr"
    override val defaultDeviceName = "Pixel test"

    override fun batteryPercent() = battery

    override fun isCharging() = charging
}

class FakeWifi(
    var network: WifiNetwork? = WifiNetwork("Maison", "aa:bb", -60, 2437),
    var nearby: List<WifiNetwork> = emptyList(),
) : WifiProvider {
    override val capabilities = PlatformCapabilities.ANDROID

    override suspend fun connected() = network

    override suspend fun scan() = nearby
}

class FakeProber(
    var online: Boolean = true,
) : NetworkProber {
    var next: (ProbeTarget) -> ProbeResult = { ProbeResult.of(listOf(20.0, 22.0, 21.0, 25.0, 23.0)) }
    val calls = mutableListOf<ProbeTarget>()

    override suspend fun probe(
        target: ProbeTarget,
        count: Int,
    ): ProbeResult {
        calls += target
        return next(target)
    }

    override fun currentNetworkType() = NetworkType.WIFI

    override fun isOnline() = online
}

class NoScanner : BleScanner {
    override val radioState = MutableStateFlow(RadioState.ON)

    override fun advertisements(): Flow<Advertisement> = emptyFlow()

    override suspend fun readBatteryLevel(platformId: String): Int? = 77
}

/**
 * Serveur simulé qui reproduit sync_push / sync_pull : user_id forcé, « la dernière modification gagne »,
 * modified_at borné à +5 min, curseur (updated_at, id).
 */
class FakeServer(
    private val clock: FakeClock,
) {
    val tables = mutableMapOf<String, MutableMap<String, JsonObject>>()
    val upserts = mutableMapOf<String, MutableList<JsonObject>>()
    var failNext: BackendException? = null
    private var tick = 0L

    /** Ligne que le serveur refuse toujours (contrainte) : tout envoi qui la contient échoue. */
    var rejectId: String? = null
    var rejectStatus = 400

    private fun reject(rows: JsonArray) {
        if (rows.any { it.jsonObject.str("id") == rejectId && rejectId != null }) {
            throw BackendException(rejectStatus, "refused", "refus")
        }
    }

    fun remote(): RemoteSync =
        object : RemoteSync {
            override suspend fun push(
                table: String,
                rows: JsonArray,
            ): Int {
                failNext?.let {
                    failNext = null
                    throw it
                }
                reject(rows)
                var n = 0
                val t = tables.getOrPut(table) { mutableMapOf() }
                for (r in rows) {
                    var row = r.jsonObject
                    val key = if (table == "user_setting") "me" else row.str("id")!!
                    val mod = IsoTime.parse(row.str("modified_at")!!)!!
                    val clamped = if (mod > clock.now + 300_000) clock.now else mod
                    row = JsonObject(row + ("modified_at" to JsonPrimitive(IsoTime.format(clamped))))
                    val existing = t[key]
                    if (existing == null || IsoTime.parse(existing.str("modified_at")!!)!! < clamped) {
                        t[key] =
                            JsonObject(
                                (existing ?: emptyMap()) + row + ("updated_at" to JsonPrimitive(IsoTime.format(clock.now + (++tick)))) +
                                    ("_cursor_id" to JsonPrimitive(key)),
                            )
                        n++
                    }
                }
                return n
            }

            override suspend fun pull(
                table: String,
                afterTs: String?,
                afterId: String?,
                limit: Int,
            ): List<JsonObject> {
                val after = afterTs?.let { IsoTime.parse(it) } ?: Long.MIN_VALUE
                return (tables[table] ?: emptyMap())
                    .values
                    .map { it to IsoTime.parse(it.str("updated_at")!!)!! }
                    .filter { (o, ts) -> ts > after || (ts == after && (o.str("_cursor_id") ?: "") > (afterId ?: "")) }
                    .sortedWith(compareBy({ it.second }, { it.first.str("_cursor_id") }))
                    .take(limit)
                    .map { it.first }
            }

            override suspend fun upsert(
                table: String,
                rows: JsonArray,
                onConflict: String,
            ) {
                failNext?.let {
                    failNext = null
                    throw it
                }
                reject(rows)
                upserts.getOrPut(table) { mutableListOf() } += rows.map { it.jsonObject }
            }
        }
}

class FakeApi : ServerApi {
    override suspend fun googleToken(token: String) {}

    val events = mutableListOf<List<String?>>()
    val acks = mutableListOf<String>()
    val heartbeats = mutableListOf<Int?>()
    var eventError: Exception? = null
    var policy: VersionPolicy? = VersionPolicy("1.0.0", "1.2.0")
    val uploads = mutableListOf<String>()

    override suspend fun registerPushToken(
        appDeviceId: String,
        platform: String,
        token: String,
    ) {}

    var erased = false

    override suspend fun eraseData() {
        erased = true
    }

    override suspend fun heartbeat(
        appDeviceId: String,
        batteryPercent: Int?,
        charging: Boolean?,
        appVersion: String?,
    ) {
        heartbeats += batteryPercent
    }

    override suspend fun sentinelEvent(
        idempotencyKey: String,
        sentinelId: String,
        trackedDeviceId: String?,
        type: String,
        occurredAtIso: String,
    ): String? {
        eventError?.let { throw it }
        events += listOf(idempotencyKey, trackedDeviceId, type, occurredAtIso)
        return "evt-${events.size}"
    }

    override suspend fun ackNotification(
        notificationId: String,
        seen: Boolean,
    ) {
        acks += notificationId
    }

    override suspend fun uploadExport(
        userId: String,
        fileId: String,
        extension: String,
        mimeType: String,
        bytes: ByteArray,
    ): String = "$userId/$fileId.$extension".also { uploads += it }

    override suspend fun createShareLink(
        storagePath: String,
        ttl: String,
    ) = ShareLinkResult("link-1", "https://x/s?$ttl", T0 + 1)

    override suspend fun revokeShareLink(id: String) {}

    val deletedTokens = mutableListOf<String>()

    override suspend fun deletePushToken(appDeviceId: String) {
        deletedTokens += appDeviceId
    }

    override suspend fun activeShareLinks() = emptyList<ShareLinkResult>()

    override suspend fun sightings(trackedDeviceId: String) = emptyList<dev.assami.signaltrack.shared.remote.Sighting>()

    override suspend fun minVersion(platform: String) = policy

    override suspend fun appleToken(authorizationCode: String) {}

    override suspend fun deleteAccount() {}

    override suspend fun featureFlags(platform: String) = emptyMap<String, Int>()
}

fun ad(
    id: String,
    rssi: Int,
    at: Long,
    name: String? = "Clés",
) = Advertisement(id, name, rssi, at, manufacturerId = 0x004C)
