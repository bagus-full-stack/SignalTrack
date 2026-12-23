package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.line.DataBudget
import dev.assami.signaltrack.core.line.EpisodeKind
import dev.assami.signaltrack.core.line.LineMonitor
import dev.assami.signaltrack.core.line.LineQuality
import dev.assami.signaltrack.core.line.LineSample
import dev.assami.signaltrack.core.line.OutageCause
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.line.QualityThresholds
import dev.assami.signaltrack.core.line.percentile
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.rooms.Confidence
import dev.assami.signaltrack.core.rooms.MultiSentinelLoss
import dev.assami.signaltrack.core.rooms.RoomEstimator
import dev.assami.signaltrack.core.rooms.SentinelReading
import dev.assami.signaltrack.core.stats.MinuteAggregator
import dev.assami.signaltrack.core.stats.SamplingGate
import dev.assami.signaltrack.core.stats.SessionComparison
import dev.assami.signaltrack.core.stats.SessionStats
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnalysisTest {
    private fun m(
        ts: Long,
        rssi: Int,
        id: String = "d",
    ) = Measurement(id, ts, rssi, rssi.toDouble())

    @Test
    fun sessionStatsAndPresence() {
        val s = assertNotNull(SessionStats.of(listOf(m(0, -60), m(1_000, -70), m(2_000, -80), m(60_000, -70))))
        assertEquals(4, s.samples)
        assertEquals(-70.0, s.mean)
        assertEquals(-80, s.min)
        assertEquals(-60, s.max)
        assertEquals(2_000, s.presenceMs, "le trou de 58 s n'est pas compté")
        assertNull(SessionStats.of(emptyList()))
    }

    @Test
    fun comparisonVerdict() {
        val a = SessionStats.of(listOf(m(0, -75), m(1_000, -77)))!!
        val b = SessionStats.of(listOf(m(0, -65), m(1_000, -67)))!!
        val c = SessionComparison(a, b)
        assertEquals(10.0, c.meanDeltaDb)
        assertTrue(c.verdict().contains("meilleur"))
    }

    @Test
    fun minuteAggregation() {
        val list = listOf(m(1_000, -60), m(30_000, -70), m(61_000, -80))
        val agg = MinuteAggregator.aggregate(list)
        assertEquals(2, agg.size)
        assertEquals(-65.0, agg[0].rssiAvg)
        assertEquals(2, agg[0].samples)
        assertEquals(60_000, agg[1].minuteStartMs)
    }

    @Test
    fun samplingGateLimitsToOnePerSecond() {
        val g = SamplingGate()
        assertTrue(g.accept("d", 0))
        assertFalse(g.accept("d", 500))
        assertTrue(g.accept("e", 500))
        assertTrue(g.accept("d", 1_000))
    }

    @Test
    fun roomEstimatorIsCautious() {
        val est = RoomEstimator()
        val now = 100_000L
        assertNull(est.estimate(listOf(SentinelReading("a", "Salon", -60.0, now)), now).room, "une seule sentinelle")
        val close = listOf(SentinelReading("a", "Salon", -60.0, now), SentinelReading("b", "Cuisine", -64.0, now))
        assertNull(est.estimate(close, now).room, "écart inférieur à 6 dB")
        val clear =
            listOf(
                SentinelReading("a", "Salon", -55.0, now),
                SentinelReading("b", "Cuisine", -70.0, now),
                SentinelReading("c", "Chambre", -80.0, now),
            )
        val r = est.estimate(clear, now)
        assertEquals("Salon", r.room)
        assertEquals(Confidence.HIGH, r.confidence)
        val stale = listOf(SentinelReading("a", "Salon", -50.0, 0), SentinelReading("b", "Cuisine", -70.0, now))
        assertNull(est.estimate(stale, now).room, "les lectures anciennes sont ignorées")
    }

    @Test
    fun roomCalibrationMovesTowardTheConfirmedRoom() {
        val est = RoomEstimator()
        val now = 0L
        val readings = listOf(SentinelReading("a", "Salon", -66.0, now), SentinelReading("b", "Cuisine", -64.0, now))
        assertNull(est.estimate(readings, now).room)
        repeat(5) { est.calibrate(readings, "Salon", now) }
        assertEquals("Salon", est.estimate(readings, now).room)
    }

    @Test
    fun lossIsAggregatedAcrossSentinels() {
        val seen = mapOf("salon" to 10_000L, "cuisine" to 50_000L)
        assertFalse(MultiSentinelLoss.isLost(seen, 60_000, 100_000))
        assertTrue(MultiSentinelLoss.isLost(seen, 60_000, 110_000))
        assertTrue(MultiSentinelLoss.isLost(emptyMap(), 60_000, 0))
        assertEquals("cuisine", MultiSentinelLoss.lastSeen(seen)!!.first)
    }

    @Test
    fun probeResultComputesLossAndJitter() {
        val r = ProbeResult.of(listOf(20.0, null, 30.0, 10.0))
        assertEquals(25.0, r.lossPct)
        assertEquals(20.0, r.medianMs)
        assertEquals(15.0, r.jitterMs)
        assertEquals(100.0, ProbeResult.of(listOf(null, null)).lossPct)
    }

    @Test
    fun qualityClassification() {
        val q = QualityThresholds()
        assertEquals(LineQuality.GOOD, q.classify(ProbeResult.of(listOf(20.0, 22.0)), -55))
        assertEquals(LineQuality.FAIR, q.classify(ProbeResult.of(listOf(120.0, 110.0)), null))
        assertEquals(LineQuality.POOR, q.classify(ProbeResult.of(listOf(20.0, 22.0)), -85))
        assertEquals(LineQuality.POOR, q.classify(ProbeResult.of(listOf(null)), null))
    }

    private fun sample(
        t: Long,
        median: Double?,
        loss: Double,
        control: Boolean? = null,
    ) = LineSample(t, median, loss, null, controlReachable = control)

    @Test
    fun episodesAreDetectedAndGapsAreNotOutages() {
        val i = 60_000L
        val samples =
            listOf(
                sample(0, 20.0, 0.0),
                sample(i, 20.0, 0.0),
                sample(2 * i, null, 100.0, control = false),
                sample(3 * i, null, 100.0),
                sample(4 * i, 20.0, 0.0),
                sample(5 * i, 20.0, 20.0),
                sample(6 * i, 20.0, 0.0),
                // Trou de 1 heure : pas une coupure.
                sample(66 * i, 20.0, 0.0),
            )
        val episodes = LineMonitor().detectEpisodes(samples, i)
        assertEquals(2, episodes.size)
        assertEquals(EpisodeKind.OUTAGE, episodes[0].kind)
        assertEquals(OutageCause.LINE_DOWN, episodes[0].cause)
        assertEquals(2 * i, episodes[0].startMs)
        assertEquals(4 * i, episodes[0].endMs)
        assertEquals(EpisodeKind.DEGRADATION, episodes[1].kind)
    }

    @Test
    fun targetDownIsNotCountedAgainstAvailability() {
        val i = 60_000L
        val samples =
            (0 until 10).map { sample(it * i, 20.0, 0.0) } +
                sample(10 * i, null, 100.0, control = true) + sample(11 * i, 20.0, 0.0)
        val report = LineMonitor().report(samples, i, 0, 12 * i)
        assertEquals(1, report.outages)
        assertEquals(OutageCause.TARGET_DOWN, report.episodes.single().cause)
        assertEquals(100.0, report.availabilityPct)
    }

    @Test
    fun stabilityReport() {
        val i = 60_000L
        val samples = (0 until 9).map { sample(it * i, 20.0 + it, 0.0) } + sample(9 * i, null, 100.0, control = false)
        val report = LineMonitor().report(samples, i, 0, 10 * i)
        assertEquals(1, report.outages)
        val availability = assertNotNull(report.availabilityPct)
        assertTrue(abs(availability - 90.0) < 0.01, "disponibilité : $availability")
        assertEquals(24.0, report.medianLatencyMs)
        assertEquals(28.0, percentile((0 until 9).map { 20.0 + it }, 95.0))
    }

    @Test
    fun dataBudgetMatchesTheSpecification() {
        // F-MON-07 : un test toutes les 15 min doit rester sous 50 Mo par mois.
        assertTrue(DataBudget.fitsCap(intervalMinutes = 15, probesPerTest = 20))
        assertFalse(DataBudget.fitsCap(intervalMinutes = 1, probesPerTest = 100))
    }
}
