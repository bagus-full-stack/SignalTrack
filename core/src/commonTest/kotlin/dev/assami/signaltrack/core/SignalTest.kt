package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.signal.FilterKind
import dev.assami.signaltrack.core.signal.FilterSettings
import dev.assami.signaltrack.core.signal.KalmanFilter
import dev.assami.signaltrack.core.signal.MovingAverageFilter
import dev.assami.signaltrack.core.signal.ProximityClassifier
import dev.assami.signaltrack.core.signal.ProximityThresholds
import dev.assami.signaltrack.core.signal.radarIntervalMs
import dev.assami.signaltrack.core.signal.downsample
import dev.assami.signaltrack.core.signal.standardDeviation
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignalTest {
    @Test
    fun movingAverageUsesOnlyTheWindow() {
        val f = MovingAverageFilter(3)
        assertNull(f.current)
        assertEquals(-60.0, f.update(-60))
        assertEquals(-65.0, f.update(-70))
        assertEquals(-70.0, f.update(-80))
        assertEquals(-80.0, f.update(-90)) // -60 sort de la fenêtre
        f.reset()
        assertNull(f.current)
    }

    @Test
    fun kalmanConvergesToTheTrueValue() {
        val f = KalmanFilter(0.008, 4.0)
        var last = 0.0
        repeat(200) { last = f.update(if (it % 2 == 0) -62 else -58) }
        assertTrue(abs(last + 60.0) < 1.0, "valeur obtenue : $last")
    }

    /** Critère d'acceptation de F-BLE-04 : le lissage réduit l'écart-type d'un signal bruité. */
    @Test
    fun smoothingReducesNoiseOnSimulatedSignal() {
        val random = Random(1)
        val raw = List(1000) { (-65 + (random.nextDouble() - 0.5) * 16).toInt() }
        for (kind in FilterKind.entries) {
            val filter = FilterSettings(kind = kind).create()
            val smoothed = raw.map { filter.update(it) }.drop(20)
            val rawSd = standardDeviation(raw.drop(20).map { it.toDouble() })
            val smoothSd = standardDeviation(smoothed)
            assertTrue(smoothSd < rawSd / 2, "$kind : $smoothSd n'est pas < ${rawSd / 2}")
        }
    }

    @Test
    fun filterSettingsAreValidated() {
        assertFailsWith<IllegalArgumentException> { FilterSettings(window = 0) }
        assertFailsWith<IllegalArgumentException> { FilterSettings(measurementNoise = 0.0) }
    }

    @Test
    fun proximityLevelsFollowCalibratedThresholds() {
        val c = ProximityClassifier(ProximityThresholds(rssiAtOneMeter = -60))
        assertEquals(ProximityLevel.VERY_CLOSE, c.classify(-50.0))
        c.reset()
        assertEquals(ProximityLevel.CLOSE, c.classify(-65.0))
        c.reset()
        assertEquals(ProximityLevel.FAR, c.classify(-80.0))
        assertEquals(ProximityLevel.OUT_OF_RANGE, c.classify(null, present = false))
    }

    @Test
    fun proximityHysteresisAvoidsFlicker() {
        val c = ProximityClassifier(ProximityThresholds(rssiAtOneMeter = -60, hysteresisDb = 3))
        assertEquals(ProximityLevel.VERY_CLOSE, c.classify(-53.0)) // seuil très proche : -54
        assertEquals(ProximityLevel.VERY_CLOSE, c.classify(-55.0)) // dans l'hystérésis
        assertEquals(ProximityLevel.CLOSE, c.classify(-58.0))      // franchit -57
    }

    @Test
    fun calibrationUsesTheMedian() {
        val samples = listOf(-60, -61, -59, -62, -60, -58, -90, -60, -61, -59, -30)
        assertEquals(-60, ProximityClassifier.calibrate(samples).rssiAtOneMeter)
        assertFailsWith<IllegalArgumentException> { ProximityClassifier.calibrate(listOf(-60, -61)) }
    }

    @Test
    fun radarIsFasterWhenCloser() {
        val close = radarIntervalMs(ProximityLevel.VERY_CLOSE)!!
        val far = radarIntervalMs(ProximityLevel.FAR)!!
        assertTrue(close < far)
        assertNull(radarIntervalMs(ProximityLevel.OUT_OF_RANGE))
    }

    @Test fun reductionDUneLongueSerie() {
        assertEquals(listOf(1.0, 2.0), downsample(listOf(1.0, 2.0), 300))
        assertEquals(listOf(1.5, 3.5), downsample(listOf(1.0, 2.0, 3.0, 4.0), 2))
        assertEquals(300, downsample(List(86_400) { -60.0 }, 300).size)
    }
}
