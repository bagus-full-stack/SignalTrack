package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.identity.vendorName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VendorsTest {
    @Test
    fun knownAndUnknownVendors() {
        val expected = listOf("Apple", "Microsoft", "Samsung", "Google", "Nordic Semiconductor", "Huami")
        assertEquals(expected, listOf(0x004C, 0x0006, 0x0075, 0x00E0, 0x0059, 0x0157).map(::vendorName))
        assertEquals(expected.size, dev.assami.signaltrack.core.identity.commonVendorIds.size)
        assertNull(vendorName(0x1234))
        assertNull(vendorName(null))
    }
}
