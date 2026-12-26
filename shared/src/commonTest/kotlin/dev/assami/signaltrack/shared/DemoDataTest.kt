package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.pro.demoAnomalies
import dev.assami.signaltrack.shared.pro.demoWorkspace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DemoDataTest {
    @Test
    fun demoShowsOneSignalOneLatencyAndOneAbstention() {
        val found = demoAnomalies(1_000_000_000L, "Internet")
        assertEquals(1, found.count { it.latency })
        assertEquals(1, found.count { it.abstained })
        assertEquals(3, found.size)
        val w = demoWorkspace(1_000_000_000L)
        assertTrue(w.campaigns.all { it.projectId == w.activeProjectId })
    }
}
