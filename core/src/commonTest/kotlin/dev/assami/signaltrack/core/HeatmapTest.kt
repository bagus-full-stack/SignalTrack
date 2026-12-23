package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.rooms.SentinelReading
import dev.assami.signaltrack.core.rooms.CalibrationSample
import dev.assami.signaltrack.core.wifi.HeatPoint
import dev.assami.signaltrack.core.wifi.heatmapSvg
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeatmapTest {
    @Test
    fun roundTripAndEscaping() {
        val p = HeatPoint(0.5f, 0.25f, -60, "Salon; <a>")
        assertEquals(p, HeatPoint.decode(p.encode()))
        assertTrue("&lt;a&gt;" in heatmapSvg(listOf(p)))
    }
}

class CalibrationAccuracyTest {
    @Test
    fun precisionAvantEtApresSurLesMemesReleves() {
        val sample = CalibrationSample("Salon", listOf(SentinelReading("a", "Salon", -70.0, 0), SentinelReading("b", "Cuisine", -68.0, 0)))
        assertEquals(0 to 1, CalibrationSample.accuracy(listOf(sample), mapOf("a" to 9.0), 6.0))
    }
}
