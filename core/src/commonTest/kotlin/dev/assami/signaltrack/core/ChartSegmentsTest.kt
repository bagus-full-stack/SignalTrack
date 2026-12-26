package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.signal.chartSegments
import kotlin.test.Test
import kotlin.test.assertEquals

class ChartSegmentsTest {
    @Test
    fun splitsOnGapsOnly() {
        assertEquals(emptyList(), chartSegments(emptyList(), 10))
        assertEquals(listOf(0..0), chartSegments(listOf(5L), 10))
        assertEquals(listOf(0..1, 2..3), chartSegments(listOf(0L, 10L, 30L, 35L), 10))
    }
}
