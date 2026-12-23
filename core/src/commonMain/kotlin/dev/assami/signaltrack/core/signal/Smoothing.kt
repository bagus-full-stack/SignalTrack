package dev.assami.signaltrack.core.signal

import kotlin.math.sqrt

/** Filtre de lissage du RSSI (exigence F-BLE-04). */
interface RssiFilter {
    /** Ajoute une mesure brute et renvoie la valeur lissée. */
    fun update(rssi: Int): Double

    val current: Double?

    fun reset()
}

enum class FilterKind { MOVING_AVERAGE, KALMAN }

data class FilterSettings(
    val kind: FilterKind = FilterKind.MOVING_AVERAGE,
    /** Taille de la fenêtre de la moyenne glissante, en nombre de mesures. */
    val window: Int = 8,
    /** Bruit de processus du filtre de Kalman (variation réelle attendue). */
    val processNoise: Double = 0.008,
    /** Bruit de mesure du filtre de Kalman (variance du RSSI, en dB²). */
    val measurementNoise: Double = 4.0,
) {
    init {
        require(window in 1..120) { "window doit être entre 1 et 120" }
        require(processNoise > 0 && measurementNoise > 0) { "les bruits doivent être positifs" }
    }

    fun create(): RssiFilter =
        when (kind) {
            FilterKind.MOVING_AVERAGE -> MovingAverageFilter(window)
            FilterKind.KALMAN -> KalmanFilter(processNoise, measurementNoise)
        }
}

/** Moyenne glissante sur les [window] dernières mesures, en O(1) par mesure. */
class MovingAverageFilter(
    private val window: Int,
) : RssiFilter {
    private val buffer = IntArray(window)
    private var count = 0
    private var index = 0
    private var sum = 0L

    init {
        require(window >= 1)
    }

    override fun update(rssi: Int): Double {
        if (count == window) sum -= buffer[index] else count++
        buffer[index] = rssi
        sum += rssi
        index = (index + 1) % window
        return sum.toDouble() / count
    }

    override val current: Double? get() = if (count == 0) null else sum.toDouble() / count

    override fun reset() {
        count = 0
        index = 0
        sum = 0
    }
}

/** Filtre de Kalman unidimensionnel, adapté à un signal quasi constant et bruité. */
class KalmanFilter(
    private val processNoise: Double,
    private val measurementNoise: Double,
) : RssiFilter {
    private var estimate: Double? = null
    private var errorCovariance = 1.0

    override fun update(rssi: Int): Double {
        val previous = estimate
        if (previous == null) {
            estimate = rssi.toDouble()
            errorCovariance = measurementNoise
            return rssi.toDouble()
        }
        val predictedCovariance = errorCovariance + processNoise
        val gain = predictedCovariance / (predictedCovariance + measurementNoise)
        val next = previous + gain * (rssi - previous)
        errorCovariance = (1 - gain) * predictedCovariance
        estimate = next
        return next
    }

    override val current: Double? get() = estimate

    override fun reset() {
        estimate = null
        errorCovariance = 1.0
    }
}

/** Écart-type d'une série, utilisé pour vérifier l'efficacité du lissage. */
fun standardDeviation(values: List<Double>): Double {
    if (values.size < 2) return 0.0
    val mean = values.average()
    return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
}

/** Réduit une série à [max] points (moyenne par tranche) pour tracer 24 h sans geler l'écran. */
fun downsample(
    values: List<Double>,
    max: Int,
): List<Double> =
    if (values.size <= max) {
        values
    } else {
        List(max) { i -> values.subList((i.toLong() * values.size / max).toInt(), ((i + 1L) * values.size / max).toInt()).average() }
    }
