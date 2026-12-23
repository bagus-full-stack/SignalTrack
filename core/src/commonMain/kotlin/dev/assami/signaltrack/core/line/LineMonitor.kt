package dev.assami.signaltrack.core.line

import dev.assami.signaltrack.core.CoreStrings
import dev.assami.signaltrack.core.L10n.t
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Diagnostic et surveillance de la ligne (sections 5.10 et 5.16).
 * La latence est mesurée par requêtes HTTP ou TCP : le ping ICMP n'est pas disponible sur mobile.
 */
data class ProbeResult(
    val sent: Int,
    val received: Int,
    val medianMs: Double?,
    val minMs: Double?,
    val maxMs: Double?,
    val jitterMs: Double?,
) {
    val lossPct: Double get() = if (sent == 0) 0.0 else (sent - received) * 100.0 / sent

    companion object {
        /** [rtts] : temps aller-retour en ms, null pour une sonde perdue. */
        fun of(rtts: List<Double?>): ProbeResult {
            val ok = rtts.filterNotNull()
            val jitter = if (ok.size < 2) null else ok.zipWithNext { a, b -> abs(b - a) }.average()
            return ProbeResult(
                sent = rtts.size,
                received = ok.size,
                medianMs = median(ok),
                minMs = ok.minOrNull(),
                maxMs = ok.maxOrNull(),
                jitterMs = jitter,
            )
        }
    }
}

enum class NetworkType { WIFI, CELLULAR, OTHER }

enum class LineQuality { GOOD, FAIR, POOR }

/** Qualité synthétique (F-NET-03), avec des seuils documentés et réglables. */
data class QualityThresholds(
    val goodLatencyMs: Double = 60.0,
    val poorLatencyMs: Double = 200.0,
    val goodLossPct: Double = 1.0,
    val poorLossPct: Double = 5.0,
    val goodRssi: Int = -65,
    val poorRssi: Int = -80,
) {
    /** [rssi] est null sur iOS, qui ne fournit pas le RSSI Wi-Fi. */
    fun classify(
        result: ProbeResult,
        rssi: Int?,
    ): LineQuality {
        val latency = result.medianMs ?: return LineQuality.POOR
        val loss = result.lossPct
        val poor = latency > poorLatencyMs || loss > poorLossPct || (rssi != null && rssi < poorRssi)
        if (poor) return LineQuality.POOR
        val good = latency <= goodLatencyMs && loss <= goodLossPct && (rssi == null || rssi >= goodRssi)
        return if (good) LineQuality.GOOD else LineQuality.FAIR
    }
}

/** Un test planifié agrégé (table line_probe). */
data class LineSample(
    val timestampMs: Long,
    val medianMs: Double?,
    val lossPct: Double,
    val jitterMs: Double?,
    val networkType: NetworkType = NetworkType.WIFI,
    val rssi: Int? = null,
    /** Résultat de la sonde vers la cible de contrôle, faite seulement après un échec (F-MON-08). */
    val controlReachable: Boolean? = null,
    /** Canal Wi-Fi au moment de la mesure (Android seulement, F-MON-05). */
    val channel: Int? = null,
)

enum class EpisodeKind { OUTAGE, DEGRADATION }

enum class OutageCause { LINE_DOWN, TARGET_DOWN, UNKNOWN }

data class LineEpisode(
    val kind: EpisodeKind,
    val startMs: Long,
    val endMs: Long?,
    val cause: OutageCause = OutageCause.UNKNOWN,
) {
    fun durationMs(nowMs: Long): Long = (endMs ?: nowMs) - startMs
}

data class EpisodeConfig(
    val degradationLossPct: Double = 5.0,
    val degradationLatencyFactor: Double = 3.0,
    /** Une période sans mesure plus longue que intervalle × facteur est un trou, jamais une coupure. */
    val gapFactor: Double = 2.5,
    val baselineWindowMs: Long = 24 * 3_600_000L,
    val minBaselineSamples: Int = 6,
    /** Latence de référence quand l'historique est trop court. */
    val fallbackBaselineMs: Double = 80.0,
)

/** Conclusion prudente sur un épisode, avec les mesures qui la fondent (F-MON-05). */
fun LineMonitor.conclude(
    episode: LineEpisode,
    samples: List<LineSample>,
    nowMs: Long,
): String {
    val during = samples.filter { it.timestampMs in episode.startMs..(episode.endMs ?: nowMs) }
    if (during.isEmpty()) return t(CoreStrings.notEnoughReadingsToConclude)
    val weak = during.count { it.rssi != null && it.rssi < -75 }
    val cellular = during.count { it.networkType == NetworkType.CELLULAR }
    val level = if (during.size >= 3) t(CoreStrings.mediumConfidence) else t(CoreStrings.lowConfidence)
    val conclusion =
        when {
            weak * 2 > during.size -> t(CoreStrings.wiFiWasWeakOf(weak, during.size))
            episode.cause == OutageCause.TARGET_DOWN -> t(CoreStrings.theControlTargetAnsweredThe)
            cellular * 2 > during.size -> t(CoreStrings.readingsTakenOnTheMobile)
            else -> t(CoreStrings.wiFiSignalDoesNot(during.size))
        }
    val channels = during.mapNotNull { it.channel }.distinct().sorted()
    val onChannel = if (channels.isEmpty()) "" else " " + t(CoreStrings.wiFiChannel(channels.joinToString()))
    return "$conclusion ($level)$onChannel"
}

class LineMonitor(
    private val config: EpisodeConfig = EpisodeConfig(),
) {
    fun isOutage(s: LineSample) = s.lossPct >= 100.0

    fun isDegraded(
        s: LineSample,
        baselineMs: Double,
    ): Boolean =
        !isOutage(s) && (
            s.lossPct > config.degradationLossPct ||
                (s.medianMs != null && s.medianMs > baselineMs * config.degradationLatencyFactor)
        )

    /** Médiane des latences des 24 h précédant [atMs]. */
    fun baselineAt(
        samples: List<LineSample>,
        atMs: Long,
    ): Double {
        val window =
            samples
                .filter { it.timestampMs < atMs && atMs - it.timestampMs <= config.baselineWindowMs }
                .mapNotNull { it.medianMs }
        return if (window.size < config.minBaselineSamples) config.fallbackBaselineMs else median(window)!!
    }

    /** Détecte les épisodes de coupure et de dégradation (F-MON-03). */
    @Suppress("NestedBlockDepth")
    fun detectEpisodes(
        samples: List<LineSample>,
        intervalMs: Long,
    ): List<LineEpisode> {
        val sorted = samples.sortedBy { it.timestampMs }
        val episodes = mutableListOf<LineEpisode>()
        var open: LineEpisode? = null
        var previous: LineSample? = null
        val maxGap = (intervalMs * config.gapFactor).toLong()
        for (s in sorted) {
            val prev = previous
            if (open != null && prev != null && s.timestampMs - prev.timestampMs > maxGap) {
                // Trou de mesure : l'épisode est clos à la dernière mesure connue.
                episodes += open.copy(endMs = prev.timestampMs + intervalMs)
                open = null
            }
            val kind =
                when {
                    isOutage(s) -> EpisodeKind.OUTAGE
                    isDegraded(s, baselineAt(sorted, s.timestampMs)) -> EpisodeKind.DEGRADATION
                    else -> null
                }
            val current = open
            if (current != null && current.kind != kind) {
                episodes += current.copy(endMs = s.timestampMs)
                open = null
            }
            if (kind != null && open == null) {
                val cause =
                    if (kind == EpisodeKind.OUTAGE) {
                        when (s.controlReachable) {
                            true -> OutageCause.TARGET_DOWN
                            false -> OutageCause.LINE_DOWN
                            null -> OutageCause.UNKNOWN
                        }
                    } else {
                        OutageCause.UNKNOWN
                    }
                open = LineEpisode(kind, s.timestampMs, null, cause)
            }
            previous = s
        }
        open?.let { episodes += it }
        return episodes
    }

    /** Rapport de stabilité sur une période (F-MON-04). */
    fun report(
        samples: List<LineSample>,
        intervalMs: Long,
        fromMs: Long,
        toMs: Long,
    ): StabilityReport {
        val inPeriod = samples.filter { it.timestampMs in fromMs..toMs }.sortedBy { it.timestampMs }
        val episodes = detectEpisodes(inPeriod, intervalMs)
        val measuredMs = measuredTime(inPeriod, intervalMs, toMs)
        val outageMs =
            episodes
                .filter { it.kind == EpisodeKind.OUTAGE && it.cause != OutageCause.TARGET_DOWN }
                .sumOf { it.durationMs(toMs) }
        val latencies = inPeriod.mapNotNull { it.medianMs }
        return StabilityReport(
            fromMs = fromMs,
            toMs = toMs,
            availabilityPct = if (measuredMs == 0L) null else (100.0 * (measuredMs - outageMs).coerceAtLeast(0) / measuredMs),
            coveragePct = 100.0 * measuredMs / (toMs - fromMs).coerceAtLeast(1),
            episodes = episodes,
            worst = episodes.maxByOrNull { it.durationMs(toMs) },
            medianLatencyMs = median(latencies),
            p95LatencyMs = percentile(latencies, 95.0),
        )
    }

    private fun measuredTime(
        samples: List<LineSample>,
        intervalMs: Long,
        toMs: Long,
    ): Long {
        if (samples.isEmpty()) return 0
        val maxGap = (intervalMs * config.gapFactor).toLong()
        var total = 0L
        for (i in samples.indices) {
            val next = samples.getOrNull(i + 1)?.timestampMs ?: minOf(samples[i].timestampMs + intervalMs, toMs)
            val delta = next - samples[i].timestampMs
            total += if (delta > maxGap) intervalMs else delta
        }
        return total
    }
}

data class StabilityReport(
    val fromMs: Long,
    val toMs: Long,
    /** Null quand aucune mesure n'existe sur la période. */
    val availabilityPct: Double?,
    val coveragePct: Double,
    val episodes: List<LineEpisode>,
    val worst: LineEpisode?,
    val medianLatencyMs: Double?,
    val p95LatencyMs: Double?,
) {
    val outages: Int get() = episodes.count { it.kind == EpisodeKind.OUTAGE }
    val degradations: Int get() = episodes.count { it.kind == EpisodeKind.DEGRADATION }
}

/** Plafond de données de la surveillance (F-MON-07) : estimation du volume mensuel. */
object DataBudget {
    const val MONTHLY_CAP_BYTES = 50L * 1024 * 1024

    fun monthlyBytes(
        intervalMinutes: Int,
        probesPerTest: Int,
        bytesPerProbe: Int = 600,
    ): Long {
        require(intervalMinutes >= 1 && probesPerTest >= 1)
        val testsPerMonth = 30L * 24 * 60 / intervalMinutes
        return testsPerMonth * probesPerTest * bytesPerProbe
    }

    fun fitsCap(
        intervalMinutes: Int,
        probesPerTest: Int,
        bytesPerProbe: Int = 600,
    ) = monthlyBytes(intervalMinutes, probesPerTest, bytesPerProbe) <= MONTHLY_CAP_BYTES
}

fun median(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val s = values.sorted()
    return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
}

/** Percentile par la méthode du rang le plus proche. */
fun percentile(
    values: List<Double>,
    p: Double,
): Double? {
    if (values.isEmpty()) return null
    val s = values.sorted()
    val rank = ceil(p / 100.0 * s.size).toInt().coerceIn(1, s.size)
    return s[rank - 1]
}
