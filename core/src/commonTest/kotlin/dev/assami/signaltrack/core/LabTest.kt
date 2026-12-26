package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.lab.Anomalies
import dev.assami.signaltrack.core.lab.Sample
import dev.assami.signaltrack.core.lab.adStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LabTest {
    private fun minutes(vararg values: Pair<Int, Double>) = values.flatMap { (n, v) -> List(n) { v } }.mapIndexed { i, v -> Sample(i * 60_000L, v) }

    @Test
    fun adStatsCountsIntervalAndGaps() {
        val s = adStats(listOf(0L, 250L, 500L, 750L, 10_750L).map { Sample(it, -60.0) })!!
        assertEquals(250L, s.intervalMs)
        assertEquals(1, s.gaps)
        assertEquals(10_000L, s.maxGapMs)
        assertEquals(0.0, s.deviation)
        assertTrue(s.receivedPct < 20)
    }

    @Test
    fun sustainedDropIsAnAnomalyAndShortOneIsNot() {
        val long = Anomalies.signal("a", minutes(30 to -60.0, 20 to -80.0, 10 to -60.0)).single()
        assertEquals(-20, long.gap)
        assertEquals(20, long.samples)
        assertTrue(Anomalies.signal("a", minutes(30 to -60.0, 5 to -80.0, 10 to -60.0)).isEmpty())
    }

    @Test
    fun smallSampleAbstains() {
        assertTrue(Anomalies.signal("a", minutes(4 to -60.0)).single().abstained)
    }

    @Test
    fun latencySpikeNeedsThreeInARow() {
        assertEquals(1, Anomalies.latency("w", minutes(30 to 20.0, 3 to 140.0, 5 to 20.0)).size)
        assertTrue(Anomalies.latency("w", minutes(30 to 20.0, 2 to 140.0, 5 to 20.0)).isEmpty())
    }
}
