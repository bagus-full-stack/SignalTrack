package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.signal.ProximityThresholds
import dev.assami.signaltrack.core.signal.radarPosition
import dev.assami.signaltrack.core.signal.radarRadius
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RadarPositionTest {
    private fun distance(rssi: Double) = radarPosition("AA:BB", rssi).let { hypot(it.first, it.second) }

    @Test
    fun strongerSignalIsCloserToTheCenterAndStaysInside() {
        assertTrue(distance(-45.0) < distance(-85.0))
        assertEquals(0.15f, distance(-10.0), 0.001f)
        assertEquals(1f, distance(-120.0), 0.001f)
    }

    @Test
    fun proximityZonesNestInsideTheRadar() {
        val t = ProximityThresholds()
        val veryClose = radarRadius(t.veryCloseAbove.toDouble())
        val close = radarRadius(t.closeAbove.toDouble())
        assertTrue(veryClose in 0.15f..close && close < 1f)
    }

    @Test
    fun sameDeviceKeepsItsAngle() {
        assertEquals(radarPosition("AA:BB", -60.0), radarPosition("AA:BB", -60.0))
    }
}
