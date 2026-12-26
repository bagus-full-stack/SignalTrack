package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.signal.chartSegments
import dev.assami.signaltrack.core.signal.nearestIndex
import kotlin.test.Test
import kotlin.test.assertEquals

class ChartSegmentsTest {
    @Test
    fun splitsOnGapsOnly() {
        assertEquals(emptyList(), chartSegments(emptyList(), 10))
        assertEquals(listOf(0..0), chartSegments(listOf(5L), 10))
        assertEquals(listOf(0..1, 2..3), chartSegments(listOf(0L, 10L, 30L, 35L), 10))
    }

    @Test
    fun nearestSampleIsPickedAndClampedAtTheEnds() {
        val times = listOf(0L, 10L, 30L)
        assertEquals(0, nearestIndex(times, -5))
        assertEquals(1, nearestIndex(times, 12))
        assertEquals(2, nearestIndex(times, 21))
        assertEquals(2, nearestIndex(times, 99))
    }
}
