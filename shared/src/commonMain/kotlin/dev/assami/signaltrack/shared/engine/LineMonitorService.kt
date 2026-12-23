package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.core.line.DataBudget
import dev.assami.signaltrack.core.line.EpisodeConfig
import dev.assami.signaltrack.core.line.EpisodeKind
import dev.assami.signaltrack.core.line.LineEpisode
import dev.assami.signaltrack.core.line.LineMonitor
import dev.assami.signaltrack.core.line.LineQuality
import dev.assami.signaltrack.core.line.LineSample
import dev.assami.signaltrack.core.line.NetworkType
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.line.QualityThresholds
import dev.assami.signaltrack.core.line.StabilityReport
import dev.assami.signaltrack.core.line.conclude
import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.LineEpisodeRecord
import dev.assami.signaltrack.shared.model.LineProbeRecord
import dev.assami.signaltrack.shared.model.qualityThresholds
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.IdGenerator
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.platform.WifiProvider
import dev.assami.signaltrack.shared.store.Repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LineState(
    val enabled: Boolean = false,
    val lastProbe: LineProbeRecord? = null,
    val lastQuality: LineQuality? = null,
    val openOutageSinceMs: Long? = null,
    val running: Boolean = false,
    /** Plafond mensuel de données atteint : tests automatiques suspendus. */
    val capped: Boolean = false,
)

/**
 * Surveillance planifiée de la connexion (section 5.16) : sonde périodique (WorkManager 15 min
 * minimum sur Android, BGTaskScheduler opportuniste sur iOS), épisodes de coupure et de dégradation,
 * cible témoin pour distinguer une coupure de la ligne d'une panne de la cible.
 */
class LineMonitorService(
    private val repo: Repository,
    private val prober: NetworkProber,
    private val wifi: WifiProvider,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val notifier: Notifier,
    private val appDeviceId: suspend () -> String,
    private val primaryTarget: () -> ProbeTarget,
    private val onLineEvent: suspend (outage: Boolean, atMs: Long) -> Unit = { _, _ -> },
) {
    private val _state = MutableStateFlow(LineState())
    val state: StateFlow<LineState> = _state.asStateFlow()

    /** Exécute une mesure (appelée par le planificateur ou le bouton « Tester maintenant »). */
    suspend fun runOnce(
        manual: Boolean = false,
        probes: Int = PROBES_PER_TEST,
    ): LineProbeRecord? {
        // F-MON-07 : les tests automatiques évitent le réseau mobile et s'arrêtent au plafond mensuel.
        if (!manual) {
            if (prober.currentNetworkType() == NetworkType.CELLULAR && !repo.store.settings().lineOnCellular) return null
            val capped = capReached()
            _state.value = _state.value.copy(capped = capped)
            if (capped) return null
        }
        _state.value = _state.value.copy(running = true)
        try {
            val now = clock.nowMs()
            val type = prober.currentNetworkType()
            val result: ProbeResult = if (prober.isOnline()) prober.probe(primaryTarget(), probes) else ProbeResult.of(List(probes) { null })
            // Cible témoin seulement en cas d'échec total : distingue ligne coupée et cible en panne.
            val control =
                if (result.received == 0 && prober.isOnline()) {
                    delay(1_000)
                    prober.probe(controlTarget(), 2).received > 0
                } else {
                    null
                }
            val network = if (type == NetworkType.WIFI) runCatching { wifi.connected() }.getOrNull() else null
            val rssi = network?.rssi
            val record =
                LineProbeRecord(
                    channel = network?.channel,
                    id = ids.uuid(),
                    appDeviceId = appDeviceId(),
                    probedMs = now,
                    medianMs = result.medianMs,
                    lossPct = result.lossPct,
                    jitterMs = result.jitterMs,
                    networkType = type.name.lowercase(),
                    rssi = rssi,
                    controlReachable = control,
                )
            repo.store.insertProbe(record)
            updateEpisodes(now)
            _state.value =
                _state.value.copy(
                    lastProbe = record,
                    lastQuality =
                        repo.store
                            .settings()
                            .qualityThresholds()
                            .classify(result, rssi),
                )
            return record
        } finally {
            _state.value = _state.value.copy(running = false)
        }
    }

    private suspend fun controlTarget() =
        repo.store
            .settings()
            .lineControlTarget
            ?.let { ProbeTarget(it, 443, useHttp = false) } ?: ProbeTarget.CONTROL

    private suspend fun capReached(): Boolean {
        val now = clock.nowMs()
        val tests = repo.store.probes(now - 30 * DAY_MS, now).size
        return tests.toLong() * PROBES_PER_TEST * BYTES_PER_PROBE >= DataBudget.MONTHLY_CAP_BYTES
    }

    private suspend fun monitor(): LineMonitor {
        val s = repo.store.settings()
        return LineMonitor(EpisodeConfig(degradationLossPct = s.lineDegradedLossPct.toDouble(), degradationLatencyFactor = s.lineLatencyFactor.toDouble()))
    }

    suspend fun conclusions(
        episodes: List<LineEpisode>,
        fromMs: Long,
        toMs: Long,
    ): Map<Long, String> {
        val all = samples(fromMs, toMs)
        val m = monitor()
        return episodes.associate { it.startMs to m.conclude(it, all, toMs) }
    }

    /** Couples (RSSI, latence) sur une même chronologie (F-NET-04). */
    suspend fun timeline(
        fromMs: Long,
        toMs: Long,
    ): List<Pair<Int, Double>> = samples(fromMs, toMs).sortedBy { it.timestampMs }.mapNotNull { s -> s.rssi?.let { r -> s.medianMs?.let { r to it } } }

    suspend fun latencies(
        fromMs: Long,
        toMs: Long,
    ): List<Double> = samples(fromMs, toMs).sortedBy { it.timestampMs }.mapNotNull { it.medianMs }

    private suspend fun samples(
        fromMs: Long,
        toMs: Long,
    ): List<LineSample> =
        repo.store.probes(fromMs, toMs).map {
            LineSample(
                timestampMs = it.probedMs,
                medianMs = it.medianMs,
                lossPct = it.lossPct,
                jitterMs = it.jitterMs,
                networkType = NetworkType.entries.firstOrNull { t -> t.name.equals(it.networkType, true) } ?: NetworkType.OTHER,
                rssi = it.rssi,
                channel = it.channel,
                controlReachable = it.controlReachable,
            )
        }

    /** Recalcule les épisodes des dernières 24 h et notifie l'ouverture ou la fin d'une coupure. */
    internal suspend fun updateEpisodes(nowMs: Long) {
        val settings = repo.store.settings()
        val interval = settings.lineIntervalMinutes * 60_000L
        val episodes = monitor().detectEpisodes(samples(nowMs - DAY_MS, nowMs), interval)
        val known = repo.store.lineEpisodes()
        val deviceId = appDeviceId()
        for (e in episodes) {
            val existing = known.firstOrNull { it.startedMs == e.startMs && it.kind == e.kind.name.lowercase() }
            val record =
                LineEpisodeRecord(
                    id = existing?.id ?: ids.uuid(),
                    appDeviceId = deviceId,
                    kind = e.kind.name.lowercase(),
                    cause = e.cause.name.lowercase(),
                    startedMs = e.startMs,
                    endedMs = e.endMs,
                    modifiedMs = nowMs,
                )
            if (existing == null || existing.endedMs != record.endedMs || existing.cause != record.cause) repo.saveLineEpisode(record)
        }
        val openOutage = episodes.lastOrNull { it.kind == EpisodeKind.OUTAGE && it.endMs == null }
        val delayMs = settings.lineOutageAlertMinutes * 60_000L
        val alerted = repo.store.meta(META_ALERTED_OUTAGE)
        if (openOutage != null && alerted == null && nowMs - openOutage.startMs >= delayMs) {
            repo.store.putMeta(META_ALERTED_OUTAGE, openOutage.startMs.toString())
            repo.log(JournalType.LINE_OUTAGE, null, openOutage.startMs, mapOf("cause" to openOutage.cause.name.lowercase()))
            notify(
                NotificationKind.LINE_OUTAGE,
                t(SharedStrings.connectionLost),
                t(SharedStrings.theConnectionHasNotResponded(fmtTime(openOutage.startMs, nowMs))),
                nowMs,
            )
            onLineEvent(true, openOutage.startMs)
        } else if (openOutage == null && alerted != null) {
            repo.store.putMeta(META_ALERTED_OUTAGE, null)
            repo.log(JournalType.LINE_RESTORED, null, nowMs, mapOf("down_s" to ((nowMs - alerted.toLong()) / 1000).toString()))
            notify(NotificationKind.LINE_RESTORED, t(SharedStrings.connectionRestored), t(SharedStrings.theConnectionWorksAgain), nowMs)
            onLineEvent(false, nowMs)
        }
        _state.value = _state.value.copy(openOutageSinceMs = openOutage?.startMs, enabled = settings.lineMonitoring)
    }

    private fun notify(
        kind: NotificationKind,
        title: String,
        body: String,
        at: Long,
    ) {
        notifier.show(AlertNotification(kind, null, title, body, at))
    }

    private fun fmtTime(
        startMs: Long,
        nowMs: Long,
    ): String {
        val min = ((nowMs - startMs) / 60_000).coerceAtLeast(1)
        return if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
    }

    suspend fun report(
        fromMs: Long,
        toMs: Long,
    ): StabilityReport {
        val interval = repo.store.settings().lineIntervalMinutes * 60_000L
        return monitor().report(samples(fromMs, toMs), interval, fromMs, toMs)
    }

    suspend fun episodes(
        fromMs: Long,
        toMs: Long,
    ): List<LineEpisode> {
        val interval = repo.store.settings().lineIntervalMinutes * 60_000L
        return monitor().detectEpisodes(samples(fromMs, toMs), interval)
    }

    /** Estimation de la consommation mensuelle, affichée avant l'activation (F-LIN-07). */
    fun monthlyBudgetBytes(intervalMinutes: Int): Long = DataBudget.monthlyBytes(intervalMinutes, PROBES_PER_TEST)

    companion object {
        const val PROBES_PER_TEST = 5
        const val BYTES_PER_PROBE = 600
        const val META_ALERTED_OUTAGE = "line_alerted_outage"
        const val DAY_MS = 24 * 3_600_000L
    }
}
