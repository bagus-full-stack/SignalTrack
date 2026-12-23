package dev.assami.signaltrack.core.stats

import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.model.Measurement
import kotlin.math.sqrt

/** Statistiques d'une session (F-ANA-03), identiques sur Android et iOS. */
data class SessionStats(
    val samples: Int,
    val mean: Double,
    val min: Int,
    val max: Int,
    val stdDev: Double,
    /** Durée cumulée pendant laquelle l'appareil était détecté. */
    val presenceMs: Long,
    val firstMs: Long,
    val lastMs: Long,
) {
    companion object {
        /**
         * Calcule les statistiques ; deux mesures séparées de plus de [gapMs] marquent
         * une absence, qui n'est pas comptée dans la durée de présence.
         */
        fun of(measurements: List<Measurement>, gapMs: Long = 10_000): SessionStats? {
            if (measurements.isEmpty()) return null
            val sorted = measurements.sortedBy { it.timestampMs }
            val values = sorted.map { it.rssiRaw }
            val mean = values.average()
            val variance = if (values.size < 2) 0.0
            else values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
            var presence = 0L
            for (i in 1 until sorted.size) {
                val delta = sorted[i].timestampMs - sorted[i - 1].timestampMs
                if (delta <= gapMs) presence += delta
            }
            return SessionStats(
                samples = values.size,
                mean = mean,
                min = values.min(),
                max = values.max(),
                stdDev = sqrt(variance),
                presenceMs = presence,
                firstMs = sorted.first().timestampMs,
                lastMs = sorted.last().timestampMs,
            )
        }
    }
}

/** Comparaison de deux sessions (F-JRN-03). */
data class SessionComparison(val a: SessionStats, val b: SessionStats) {
    /** Écart de RSSI moyen, en dB : positif si la session B a un meilleur signal. */
    val meanDeltaDb: Double get() = b.mean - a.mean
    val stabilityDeltaDb: Double get() = a.stdDev - b.stdDev

    fun verdict(): String = when {
        meanDeltaDb >= 3 -> t("Le signal est meilleur de ${fmt(meanDeltaDb)} dB dans la seconde session.", "Signal is ${fmt(meanDeltaDb)} dB better in the second session.")
        meanDeltaDb <= -3 -> t("Le signal est moins bon de ${fmt(-meanDeltaDb)} dB dans la seconde session.", "Signal is ${fmt(-meanDeltaDb)} dB worse in the second session.")
        else -> t("Pas de différence significative de signal (écart de ${fmt(meanDeltaDb)} dB).", "No significant signal difference (${fmt(meanDeltaDb)} dB).")
    }

    private fun fmt(v: Double): String = ((v * 10).toLong() / 10.0).toString()
}

/** Agrégat d'une minute, seule forme de mesure synchronisée avec le serveur. */
data class MinuteAggregate(
    val deviceId: String,
    val minuteStartMs: Long,
    val rssiAvg: Double,
    val rssiMin: Int,
    val rssiMax: Int,
    val samples: Int,
)

object MinuteAggregator {
    fun aggregate(measurements: List<Measurement>): List<MinuteAggregate> =
        measurements.groupBy { it.deviceId to (it.timestampMs / 60_000) * 60_000 }
            .map { (key, list) ->
                MinuteAggregate(
                    deviceId = key.first,
                    minuteStartMs = key.second,
                    rssiAvg = list.map { it.rssiRaw }.average(),
                    rssiMin = list.minOf { it.rssiRaw },
                    rssiMax = list.maxOf { it.rssiRaw },
                    samples = list.size,
                )
            }
            .sortedWith(compareBy({ it.deviceId }, { it.minuteStartMs }))
}

/** Échantillonnage de l'historique : au plus une mesure par seconde et par appareil (section 10). */
class SamplingGate(private val minIntervalMs: Long = 1_000) {
    private val last = HashMap<String, Long>()

    fun accept(deviceId: String, timestampMs: Long): Boolean {
        val previous = last[deviceId]
        if (previous != null && timestampMs - previous < minIntervalMs) return false
        last[deviceId] = timestampMs
        return true
    }
}
