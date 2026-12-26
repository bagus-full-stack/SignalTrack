package dev.assami.signaltrack.core.lab

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Un relevé daté : annonce BLE (dBm), agrégat minute (dBm) ou test de ligne (ms). */
data class Sample(
    val atMs: Long,
    val value: Double,
)

data class AdStats(
    val count: Int,
    val average: Double,
    val last: Double,
    val deviation: Double,
    val intervalMs: Long?,
    /** Annonces reçues rapportées aux annonces attendues à l'intervalle observé, en %. */
    val receivedPct: Double,
    val gaps: Int,
    val maxGapMs: Long,
    val meanGapMs: Long,
)

const val GAP_MS = 5_000L

fun adStats(samples: List<Sample>): AdStats? {
    if (samples.isEmpty()) return null
    val average = samples.sumOf { it.value } / samples.size
    val deviation = sqrt(samples.sumOf { (it.value - average) * (it.value - average) } / samples.size)
    val deltas = samples.zipWithNext { a, b -> b.atMs - a.atMs }
    val interval = deltas.filter { it in 1..GAP_MS }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
    val span = samples.last().atMs - samples.first().atMs
    val expected = interval?.let { span / it + 1 } ?: samples.size.toLong()
    val gaps = deltas.filter { it > GAP_MS }
    return AdStats(
        count = samples.size,
        average = average,
        last = samples.last().value,
        deviation = deviation,
        intervalMs = interval,
        receivedPct = (samples.size * 100.0 / expected).coerceAtMost(100.0),
        gaps = gaps.size,
        maxGapMs = gaps.maxOrNull() ?: 0,
        meanGapMs = if (gaps.isEmpty()) 0 else gaps.sum() / gaps.size,
    )
}

/** Écart à la ligne de base ; [abstained] quand l'échantillon ne permet pas de conclure. */
data class Anomaly(
    val subject: String,
    val latency: Boolean,
    val baseline: Double,
    val measured: Double,
    val fromMs: Long,
    val toMs: Long,
    val samples: Int,
    val abstained: Boolean = false,
) {
    val gap: Int get() = (measured - baseline).roundToInt()
}

object Anomalies {
    const val MIN_SAMPLES = 20
    const val SIGNAL_DROP_DB = 12.0
    private const val SIGNAL_MIN_MS = 15 * 60_000L
    private const val LATENCY_FACTOR = 4.0
    private const val LATENCY_RUN = 3

    private fun median(values: List<Double>) = values.sorted()[values.size / 2]

    private fun abstention(
        subject: String,
        latency: Boolean,
        samples: List<Sample>,
    ) = Anomaly(subject, latency, 0.0, 0.0, samples.firstOrNull()?.atMs ?: 0, samples.lastOrNull()?.atMs ?: 0, samples.size, true)

    /** Agrégats minute : plus de 12 dB sous la médiane pendant au moins 15 minutes. */
    fun signal(
        subject: String,
        minutes: List<Sample>,
    ): List<Anomaly> {
        if (minutes.size < MIN_SAMPLES) return listOf(abstention(subject, false, minutes))
        val base = median(minutes.map { it.value })
        return runs(minutes, maxStepMs = 120_000) { it < base - SIGNAL_DROP_DB }
            .filter { it.last().atMs - it.first().atMs >= SIGNAL_MIN_MS }
            .map { run -> Anomaly(subject, false, base, median(run.map { it.value }), run.first().atMs, run.last().atMs, run.size) }
    }

    /** Tests de ligne : au moins 3 relevés consécutifs au-delà de 4 fois la médiane. */
    fun latency(
        subject: String,
        probes: List<Sample>,
    ): List<Anomaly> {
        if (probes.size < MIN_SAMPLES) return listOf(abstention(subject, true, probes))
        val base = median(probes.map { it.value })
        if (abs(base) < 1.0) return emptyList()
        return runs(probes, maxStepMs = Long.MAX_VALUE) { it > base * LATENCY_FACTOR }
            .filter { it.size >= LATENCY_RUN }
            .map { run -> Anomaly(subject, true, base, median(run.map { it.value }), run.first().atMs, run.last().atMs, run.size) }
    }

    private fun runs(
        samples: List<Sample>,
        maxStepMs: Long,
        bad: (Double) -> Boolean,
    ): List<List<Sample>> {
        val result = mutableListOf<MutableList<Sample>>()
        var open = false
        for (s in samples) {
            if (!bad(s.value)) {
                open = false
                continue
            }
            if (!open || s.atMs - result.last().last().atMs > maxStepMs) result.add(mutableListOf())
            result.last().add(s)
            open = true
        }
        return result
    }
}
