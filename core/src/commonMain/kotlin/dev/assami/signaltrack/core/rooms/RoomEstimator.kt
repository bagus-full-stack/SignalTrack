package dev.assami.signaltrack.core.rooms

/**
 * Estimation de pièce à partir de plusieurs sentinelles (section 5.15).
 * Le résultat est toujours présenté comme « probablement dans … », jamais comme une position.
 */
data class SentinelReading(
    val sentinelId: String,
    val room: String,
    val smoothedRssi: Double,
    val seenAtMs: Long,
)

enum class Confidence { LOW, MEDIUM, HIGH }

data class RoomEstimate(
    /** Null = pièce indéterminée. */
    val room: String?,
    val confidence: Confidence,
    val marginDb: Double?,
    val sentinelsSeeing: Int,
)

class RoomEstimator(
    private val windowMs: Long = 30_000,
    /** Écart minimal entre les deux meilleures sentinelles pour conclure (F-ROM-03). */
    private val minMarginDb: Double = 6.0,
    /** Correction propre à chaque sentinelle, issue de l'étalonnage (F-ROM-04). */
    private val offsets: MutableMap<String, Double> = mutableMapOf(),
) {
    fun offsetOf(sentinelId: String): Double = offsets[sentinelId] ?: 0.0

    fun estimate(
        readings: List<SentinelReading>,
        nowMs: Long,
    ): RoomEstimate {
        val recent =
            readings
                .filter { nowMs - it.seenAtMs <= windowMs }
                .groupBy { it.sentinelId }
                .mapValues { (_, list) -> list.maxBy { it.seenAtMs } }
                .values
                .map { it to it.smoothedRssi + offsetOf(it.sentinelId) }
                .sortedByDescending { it.second }
        if (recent.isEmpty()) return RoomEstimate(null, Confidence.LOW, null, 0)
        if (recent.size == 1) return RoomEstimate(null, Confidence.LOW, null, 1)
        val (best, bestValue) = recent[0]
        val second = recent[1].second
        val margin = bestValue - second
        if (margin < minMarginDb) return RoomEstimate(null, Confidence.LOW, margin, recent.size)
        val confidence =
            when {
                margin >= minMarginDb * 2 && recent.size >= 3 -> Confidence.HIGH
                margin >= minMarginDb * 1.5 || recent.size >= 3 -> Confidence.MEDIUM
                else -> Confidence.LOW
            }
        return RoomEstimate(best.room, confidence, margin, recent.size)
    }

    /**
     * L'utilisateur confirme que l'appareil est dans [actualRoom] : on rapproche la sentinelle
     * de cette pièce de la meilleure valeur observée, par petits pas pour rester stable.
     */
    fun calibrate(
        readings: List<SentinelReading>,
        actualRoom: String,
        nowMs: Long,
        step: Double = 0.5,
    ) {
        val recent = readings.filter { nowMs - it.seenAtMs <= windowMs }
        val target = recent.firstOrNull { it.room == actualRoom } ?: return
        val bestOther =
            recent
                .filter { it.room != actualRoom }
                .maxOfOrNull { it.smoothedRssi + offsetOf(it.sentinelId) } ?: return
        val targetValue = target.smoothedRssi + offsetOf(target.sentinelId)
        val needed = bestOther + minMarginDb - targetValue
        if (needed > 0) {
            offsets[target.sentinelId] = offsetOf(target.sentinelId) + minOf(needed, needed * step + 1.0)
        }
    }

    fun offsets(): Map<String, Double> = offsets.toMap()
}

/** Relevé confirmé par l'utilisateur, avec les RSSI sans correction, pour mesurer l'étalonnage (F-ROM-04). */
data class CalibrationSample(
    val actualRoom: String,
    val readings: List<SentinelReading>,
) {
    companion object {
        /** Nombre de relevés bien estimés avant (sans correction) et après (avec [offsets]). */
        fun accuracy(
            samples: List<CalibrationSample>,
            offsets: Map<String, Double>,
            minMarginDb: Double,
        ): Pair<Int, Int> {
            fun hits(o: Map<String, Double>) =
                samples.count { s ->
                    val now = s.readings.maxOfOrNull { it.seenAtMs } ?: return@count false
                    RoomEstimator(minMarginDb = minMarginDb, offsets = o.toMutableMap()).estimate(s.readings, now).room == s.actualRoom
                }
            return hits(emptyMap()) to hits(offsets)
        }
    }
}

/**
 * Perte agrégée (F-ROM-05) : un appareil n'est perdu que si aucune sentinelle
 * ne l'a vu pendant le délai de perte.
 */
object MultiSentinelLoss {
    fun isLost(
        lastSeenBySentinel: Map<String, Long>,
        lossDelayMs: Long,
        nowMs: Long,
    ): Boolean {
        val mostRecent = lastSeenBySentinel.values.maxOrNull() ?: return true
        return nowMs - mostRecent >= lossDelayMs
    }

    fun lastSeen(lastSeenBySentinel: Map<String, Long>): Pair<String, Long>? = lastSeenBySentinel.maxByOrNull { it.value }?.toPair()
}
