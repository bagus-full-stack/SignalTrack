package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.platform.ClassicDevice
import dev.assami.signaltrack.shared.platform.classicOnly
import kotlin.test.Test
import kotlin.test.assertEquals

class ClassicOnlyTest {
    private val devices = listOf(ClassicDevice("AA", "Casque", true), ClassicDevice("BB", "Télé salon", false))

    @Test
    fun skipsDevicesAlreadyListedInBleAndFiltersByName() {
        assertEquals(listOf("Télé salon"), classicOnly(devices, setOf("AA"), "").map { it.name })
        assertEquals(listOf("Casque"), classicOnly(devices, emptySet(), " cas ").map { it.name })
    }
}
