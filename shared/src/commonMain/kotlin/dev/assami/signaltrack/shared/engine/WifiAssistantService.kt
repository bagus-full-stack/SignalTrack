package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.line.QualityThresholds
import dev.assami.signaltrack.core.model.WifiBand
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.core.wifi.Advice
import dev.assami.signaltrack.core.wifi.ChannelAnalyzer
import dev.assami.signaltrack.core.wifi.ChannelLoad
import dev.assami.signaltrack.core.wifi.WifiAdvisor
import dev.assami.signaltrack.core.wifi.WifiContext
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.qualityThresholds
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.platform.WifiProvider
import dev.assami.signaltrack.shared.store.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiDiagnosis(
    val atMs: Long,
    val connected: WifiNetwork?,
    val nearby: List<WifiNetwork>,
    val probe: ProbeResult?,
    val advice: List<Advice>,
    val channels24: List<ChannelLoad>,
    val channels5: List<ChannelLoad>,
    val scanThrottled: Boolean = false,
    val channels6: List<ChannelLoad> = emptyList(),
)

data class WifiState(
    val running: Boolean = false,
    val diagnosis: WifiDiagnosis? = null,
    /** Mesure de référence avant une action proposée par l'assistant (F-WAS-03). */
    val baseline: WifiDiagnosis? = null,
    val comparison: String? = null,
    val history: List<Pair<Long, Int>> = emptyList(),
)

/** Diagnostic Wi-Fi et assistant (sections 5.4 et 5.17). */
class WifiAssistantService(
    private val wifi: WifiProvider,
    private val prober: NetworkProber,
    private val repo: Repository,
    private val clock: Clock,
    private val target: () -> ProbeTarget,
) {
    private val _state = MutableStateFlow(WifiState())
    val state: StateFlow<WifiState> = _state.asStateFlow()
    private var lastSsid: String? = null

    val capabilities get() = wifi.capabilities

    /** Lecture rapide pour la courbe en direct (Android : RSSI du réseau connecté chaque seconde). */
    suspend fun sample(): WifiNetwork? {
        val c = runCatching { wifi.connected() }.getOrNull()
        val rssi = c?.rssi
        if (rssi != null) _state.value = _state.value.copy(history = (_state.value.history + (clock.nowMs() to rssi)).takeLast(300))
        c?.ssid?.let { noteNetwork(it) }
        return c
    }

    /** F-JRN-01 : le dernier réseau est conservé, un changement survenu application fermée est aussi journalisé. */
    private suspend fun noteNetwork(ssid: String) {
        val previous = lastSsid ?: repo.store.meta(META_LAST_SSID)
        if (previous == ssid) {
            lastSsid = ssid
            return
        }
        lastSsid = ssid
        repo.store.putMeta(META_LAST_SSID, ssid)
        if (previous != null) repo.log(JournalType.WIFI_CHANGED, null, clock.nowMs(), mapOf("from" to previous, "to" to ssid))
    }

    suspend fun diagnose(): WifiDiagnosis {
        _state.value = _state.value.copy(running = true)
        try {
            val connected = runCatching { wifi.connected() }.getOrNull()
            val nearby = if (wifi.capabilities.wifiScan) runCatching { wifi.scan() }.getOrDefault(emptyList()) else emptyList()
            val probe = if (prober.isOnline()) runCatching { prober.probe(target(), repo.store.settings().lineProbes) }.getOrNull() else null
            val quality =
                probe?.let {
                    repo.store
                        .settings()
                        .qualityThresholds()
                        .classify(it, connected?.rssi)
                }
            val advice = WifiAdvisor.advise(WifiContext(connected, nearby, probe, quality, wifi.capabilities))
            val d =
                WifiDiagnosis(
                    atMs = clock.nowMs(),
                    connected = connected,
                    nearby = nearby.sortedByDescending { it.rssi ?: -127 },
                    probe = probe,
                    advice = advice,
                    channels24 = ChannelAnalyzer.load(nearby, WifiBand.GHZ_2_4),
                    channels5 = ChannelAnalyzer.load(nearby, WifiBand.GHZ_5),
                    scanThrottled = wifi.scanThrottled,
                    channels6 = ChannelAnalyzer.load(nearby, WifiBand.GHZ_6),
                )
            val baseline = _state.value.baseline
            val comparison =
                if (baseline?.probe != null && probe != null) {
                    WifiAdvisor.compare(baseline.probe, probe, baseline.connected?.rssi, connected?.rssi)
                } else {
                    null
                }
            _state.value = _state.value.copy(diagnosis = d, comparison = comparison)
            return d
        } finally {
            _state.value = _state.value.copy(running = false)
        }
    }

    /** « J'essaie ce conseil » : garde la mesure actuelle pour comparer après l'action. */
    fun startComparison() {
        _state.value = _state.value.copy(baseline = _state.value.diagnosis, comparison = null)
    }

    fun clearComparison() {
        _state.value = _state.value.copy(baseline = null, comparison = null)
    }

    private companion object {
        const val META_LAST_SSID = "last_ssid"
    }
}
