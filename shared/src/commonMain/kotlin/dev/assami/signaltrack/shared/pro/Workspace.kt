package dev.assami.signaltrack.shared.pro

import dev.assami.signaltrack.core.lab.Sample
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.engine.AdvertisementListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Dernières annonces reçues par appareil, en mémoire seulement. */
class AdLog(
    private val wanted: (platformId: String) -> Boolean = { true },
) : AdvertisementListener {
    private val state = MutableStateFlow<Map<String, List<Advertisement>>>(emptyMap())
    val entries: StateFlow<Map<String, List<Advertisement>>> = state.asStateFlow()

    override suspend fun onAdvertisement(ad: Advertisement) {
        if (!wanted(ad.platformId)) return
        state.update { all ->
            if (ad.platformId !in all && all.size >= MAX_DEVICES) return@update all
            all + (ad.platformId to (all[ad.platformId].orEmpty() + ad).takeLast(MAX_PER_DEVICE))
        }
    }

    private companion object {
        const val MAX_DEVICES = 200
        const val MAX_PER_DEVICE = 200
    }
}

@Serializable
data class Project(
    val id: String,
    val name: String,
)

@Serializable
data class Site(
    val id: String,
    val projectId: String,
    val name: String,
    val profile: String = "",
)

@Serializable
data class Note(
    val projectId: String,
    val atMs: Long,
    val place: String,
    val text: String,
)

@Serializable
data class DeviceResult(
    val deviceId: String,
    val name: String,
    val average: Double,
    val deviation: Double,
    val receivedPct: Double,
    val gaps: Int,
    val count: Int,
)

@Serializable
data class Campaign(
    val id: String,
    val projectId: String? = null,
    val siteId: String? = null,
    val name: String,
    val startedMs: Long,
    val durationMs: Long,
    val smoothingSeconds: Int,
    val devices: List<DeviceResult>,
)

@Serializable
data class PlanPoint(
    val x: Float,
    val y: Float,
    val rssi: Int,
)

@Serializable
data class AccessPointPin(
    val x: Float,
    val y: Float,
    val label: String,
)

@Serializable
data class Floor(
    val name: String,
    val siteId: String? = null,
    val points: List<PlanPoint> = emptyList(),
    val accessPoints: List<AccessPointPin> = emptyList(),
)

@Serializable
data class KnownAccessPoint(
    val bssid: String,
    val ssid: String,
    val security: String? = null,
    val channel: Int? = null,
    val band: String = "",
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val change: String? = null,
)

@Serializable
data class Workspace(
    val projects: List<Project> = emptyList(),
    val activeProjectId: String? = null,
    val sites: List<Site> = emptyList(),
    val notes: List<Note> = emptyList(),
    val campaigns: List<Campaign> = emptyList(),
    val floors: List<Floor> = emptyList(),
    val accessPoints: List<KnownAccessPoint> = emptyList(),
)

/** Réseau sans chiffrement ou WEP ; « Ouvert » est le libellé rendu par Android. */
fun weakSecurity(security: String?): Boolean = security.isNullOrBlank() || listOf("Ouvert", "OPEN", "WEP").any { security.contains(it, ignoreCase = true) }

/** Met à jour l'inventaire avec un scan : première et dernière observation, changement de canal. */
fun mergeInventory(
    known: List<KnownAccessPoint>,
    scan: List<WifiNetwork>,
    nowMs: Long,
): List<KnownAccessPoint> {
    val byId = known.associateBy { it.bssid }.toMutableMap()
    for (n in scan) {
        val bssid = n.bssid ?: continue
        val old = byId[bssid]
        val moved = old?.channel != null && n.channel != null && old.channel != n.channel
        byId[bssid] =
            KnownAccessPoint(
                bssid = bssid,
                ssid = n.ssid.orEmpty(),
                security = n.security,
                channel = n.channel,
                band = n.band.name,
                firstSeenMs = old?.firstSeenMs ?: nowMs,
                lastSeenMs = nowMs,
                change = if (moved) "${old?.channel} → ${n.channel}" else old?.change,
            )
    }
    // shortcut: 500 points d'accès au plus, passer en table SQL si l'inventaire grossit.
    return byId.values.sortedByDescending { it.lastSeenMs }.take(500)
}

enum class Mismatch { SMOOTHING, MISSING_DEVICE, DURATION }

/** Ce qui rend deux campagnes difficilement comparables. */
fun mismatches(
    a: Campaign,
    b: Campaign,
): List<Mismatch> =
    buildList {
        if (a.smoothingSeconds != b.smoothingSeconds) add(Mismatch.SMOOTHING)
        if (a.devices.map { it.deviceId }.toSet() != b.devices.map { it.deviceId }.toSet()) add(Mismatch.MISSING_DEVICE)
        if (maxOf(a.durationMs, b.durationMs) > 2 * minOf(a.durationMs, b.durationMs)) add(Mismatch.DURATION)
    }

private const val META_WORKSPACE = "pro_workspace"
private val json = Json { ignoreUnknownKeys = true }

/** Gardé dans la base chiffrée locale, jamais synchronisé, effacé avec le reste des données. */
private val workspaceLock = Mutex()

/** Lève une erreur si le bloc stocké est illisible : un vide ne doit jamais l'écraser. */
suspend fun AppGraph.workspace(): Workspace = store.meta(META_WORKSPACE)?.let { json.decodeFromString<Workspace>(it) } ?: Workspace()

suspend fun AppGraph.updateWorkspace(change: (Workspace) -> Workspace): Workspace =
    workspaceLock.withLock {
        val next = change(workspace())
        store.putMeta(META_WORKSPACE, json.encodeToString(Workspace.serializer(), next))
        next
    }

fun AppGraph.newId(): String = platform.ids.uuid()

/** Campagne de test en cours : relevés des appareils choisis, pauses retirées du temps. */
class LabRecorder(
    private val now: () -> Long,
) : AdvertisementListener {
    data class Run(
        val devices: Map<String, String> = emptyMap(),
        val startedMs: Long? = null,
        val pausedAtMs: Long? = null,
        val pausedMs: Long = 0,
        /** Clé : identifiant système ; instants diminués du temps passé en pause. */
        val samples: Map<String, List<Sample>> = emptyMap(),
    )

    private val state = MutableStateFlow(Run())
    val run: StateFlow<Run> = state.asStateFlow()

    fun start(devices: Map<String, String>) {
        state.value = Run(devices = devices, startedMs = now())
    }

    fun togglePause() {
        state.update { r ->
            val paused = r.pausedAtMs
            if (paused == null) r.copy(pausedAtMs = now()) else r.copy(pausedAtMs = null, pausedMs = r.pausedMs + now() - paused)
        }
    }

    fun elapsedMs(r: Run): Long = r.startedMs?.let { (r.pausedAtMs ?: now()) - it - r.pausedMs } ?: 0

    fun stop() {
        state.value = Run()
    }

    override suspend fun onAdvertisement(ad: Advertisement) {
        state.update { r ->
            if (r.startedMs == null || r.pausedAtMs != null || ad.platformId !in r.devices) return@update r
            val list = r.samples[ad.platformId].orEmpty() + Sample(ad.timestampMs - r.pausedMs, ad.rssi.toDouble())
            // shortcut: 20 000 relevés par appareil (plus d'une heure à 4 Hz), écrire en base au-delà.
            r.copy(samples = r.samples + (ad.platformId to list.takeLast(20_000)))
        }
    }
}
