package dev.assami.signaltrack.core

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
