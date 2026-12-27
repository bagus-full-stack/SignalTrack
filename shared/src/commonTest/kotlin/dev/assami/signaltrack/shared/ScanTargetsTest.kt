package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.platform.ScanTarget
import dev.assami.signaltrack.shared.platform.screenOffTargets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScanTargetsTest {
    @Test
    fun nothingTrackedMeansNoFilter() {
        assertEquals(emptyList(), screenOffTargets(emptyList(), listOf("x")))
    }

    @Test
    fun addressesVendorsAndServices() {
        val targets = screenOffTargets(listOf("AA"), listOf("s", "s"))
        assertTrue(ScanTarget(address = "AA") in targets)
        assertTrue(ScanTarget(manufacturerId = 0x004C) in targets)
        assertEquals(1, targets.count { it.serviceUuid == "s" })
    }
}
