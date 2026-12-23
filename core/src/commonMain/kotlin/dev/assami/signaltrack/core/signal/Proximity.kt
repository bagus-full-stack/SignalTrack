package dev.assami.signaltrack.core.signal

import dev.assami.signaltrack.core.CoreStrings
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.model.ProximityLevel

/**
 * Classe le RSSI lissé en niveaux de proximité (F-ANA-01).
 * Aucune distance en mètres n'est calculée : le RSSI est trop bruité pour cela.
 *
 * Les seuils sont exprimés relativement au RSSI mesuré à 1 mètre ([rssiAtOneMeter]),
 * ce qui permet une calibration par appareil.
 */
data class ProximityThresholds(
    /** RSSI typique à 1 m. Valeur par défaut raisonnable pour un tag BLE. */
    val rssiAtOneMeter: Int = -59,
    /** Au-dessus de rssiAtOneMeter + veryCloseOffset : très proche. */
    val veryCloseOffset: Int = 6,
    /** Au-dessus de rssiAtOneMeter - closeOffset : proche. */
    val closeOffset: Int = 10,
    /** Hystérésis appliquée en descente de niveau, pour éviter les clignotements. */
    val hysteresisDb: Int = 3,
) {
    val veryCloseAbove: Int get() = rssiAtOneMeter + veryCloseOffset
    val closeAbove: Int get() = rssiAtOneMeter - closeOffset
}

class ProximityClassifier(
    var thresholds: ProximityThresholds = ProximityThresholds(),
) {
    private var last: ProximityLevel? = null

    /** Classe une valeur ; [present] = faux quand l'appareil n'est plus détecté. */
    fun classify(
        smoothedRssi: Double?,
        present: Boolean = true,
    ): ProximityLevel {
        if (!present || smoothedRssi == null) return ProximityLevel.OUT_OF_RANGE.also { last = it }
        val t = thresholds
        val raw =
            when {
                smoothedRssi >= t.veryCloseAbove -> ProximityLevel.VERY_CLOSE
                smoothedRssi >= t.closeAbove -> ProximityLevel.CLOSE
                else -> ProximityLevel.FAR
            }
        val previous = last
        // En descente de niveau, on exige de franchir le seuil de hysteresisDb avant de changer.
        val level =
            if (previous != null && previous != ProximityLevel.OUT_OF_RANGE && raw.order > previous.order) {
                val boundary = if (previous == ProximityLevel.VERY_CLOSE) t.veryCloseAbove else t.closeAbove
                if (smoothedRssi > boundary - t.hysteresisDb) previous else raw
            } else {
                raw
            }
        last = level
        return level
    }

    fun reset() {
        last = null
    }

    companion object {
        /**
         * Calibration à 1 m : médiane des mesures, robuste aux valeurs aberrantes.
         * Exige au moins 10 mesures pour être fiable.
         */
        fun calibrate(
            samples: List<Int>,
            base: ProximityThresholds = ProximityThresholds(),
        ): ProximityThresholds {
            require(samples.size >= 10) { L10n.t(CoreStrings.calibrationNeedsSamples) }
            val sorted = samples.sorted()
            val median =
                if (sorted.size % 2 == 1) {
                    sorted[sorted.size / 2]
                } else {
                    (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
                }
            return base.copy(rssiAtOneMeter = median)
        }
    }
}

/**
 * Intervalle du retour radar (F-ANA-02) : plus l'appareil est proche, plus les bips sont rapprochés.
 * Renvoie null quand l'appareil est hors de portée (aucun retour).
 */
fun radarIntervalMs(level: ProximityLevel): Long? =
    when (level) {
        ProximityLevel.VERY_CLOSE -> 200
        ProximityLevel.CLOSE -> 600
        ProximityLevel.FAR -> 1500
        ProximityLevel.OUT_OF_RANGE -> null
    }
