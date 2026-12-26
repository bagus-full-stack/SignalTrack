package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.line.NetworkType
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.presence.PresenceEvent
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.shared.engine.ExportFormat
import dev.assami.signaltrack.shared.engine.ExportService
import dev.assami.signaltrack.shared.engine.LineMonitorService
import dev.assami.signaltrack.shared.engine.SentinelCoordinator
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.model.qualityThresholds
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.remote.serverMessage
import dev.assami.signaltrack.shared.store.InMemoryLocalStore
import dev.assami.signaltrack.shared.store.Repository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewFeaturesTest {
    private val clock = FakeClock()
    private val store = InMemoryLocalStore()
    private val repo = Repository(store, clock, SeqIds())

    private fun line(prober: NetworkProber) =
        LineMonitorService(
            repo,
            prober,
            FakeWifi(),
            clock,
            SeqIds("eeeeeeee-0000-4000-8000-"),
            RecordingNotifier(),
            { "11111111-0000-4000-8000-000000000001" },
            { ProbeTarget("example.org") },
        )

    @Test fun automaticTestsSkipMobileDataUnlessAllowed() =
        runTest {
            val mobile =
                object : NetworkProber {
                    override suspend fun probe(
                        target: ProbeTarget,
                        count: Int,
                    ) = ProbeResult.of(listOf(20.0))

                    override fun currentNetworkType() = NetworkType.CELLULAR

                    override fun isOnline() = true
                }
            val svc = line(mobile)
            assertNull(svc.runOnce())
            assertNotNull(svc.runOnce(manual = true))
            repo.updateSettings { it.copy(lineOnCellular = true) }
            assertNotNull(svc.runOnce())
        }

    @Test fun lineReportAndJournalExport() =
        runTest {
            val svc = line(FakeProber())
            repeat(3) {
                svc.runOnce()
                clock.advance(15 * 60_000L)
            }
            val shared = mutableListOf<Pair<String, String>>()
            val export =
                ExportService(
                    repo,
                    clock,
                    FakeInfo(),
                    SeqIds("ffffffff-0000-4000-8000-"),
                    object : FileSharer {
                        override suspend fun share(
                            fileName: String,
                            mimeType: String,
                            bytes: ByteArray,
                        ) {
                            shared +=
                                fileName to bytes.decodeToString()
                        }
                    },
                    object : PdfRenderer {
                        override suspend fun render(
                            title: String,
                            lines: List<String>,
                            chart: List<Double>,
                            unit: String,
                        ) = "$unit ${chart.size}".encodeToByteArray()
                    },
                    null,
                    { null },
                )
            export.shareReport(export.lineReport(svc.report(T0, clock.now), svc.latencies(T0, clock.now)))
            assertEquals("ms 3", shared.last().second)
            val event = repo.log(JournalType.LOST, null, T0)
            export.shareJournal(listOf(event), ExportFormat.CSV)
            assertTrue(shared.last().second.contains(",lost,"))
            export.shareJournal(listOf(event), ExportFormat.JSON)
            assertTrue(shared.last().second.contains("\"event_type\": \"lost\""))
            assertTrue(export.activeLinks().isEmpty())
        }

    @Test fun sentinelDoesNotWaitForTheNetwork() =
        runTest {
            val api = FakeApi()
            val later = mutableListOf<suspend () -> Unit>()
            val sentinel = SentinelCoordinator(repo, api, FakeServer(clock).remote(), clock, FakeInfo(), { true }, inBackground = { later += it })
            sentinel.bind(repo.setRole(repo.thisDevice(Platform.ANDROID, "Tablette", "1.0.0"), DeviceRole.SENTINEL, "Salon"))
            val device = repo.track("p1", "Clés", null, null)
            sentinel.onPresenceEvent(device, PresenceEvent.Lost(T0, T0))
            assertEquals(0, api.events.size)
            later.forEach { it() }
            assertEquals(1, api.events.size)
        }

    @Test fun sentinelStaysQuietDuringSuspension() =
        runTest {
            val api = FakeApi()
            val sentinel = SentinelCoordinator(repo, api, FakeServer(clock).remote(), clock, FakeInfo(), { true })
            sentinel.bind(repo.setRole(repo.thisDevice(Platform.ANDROID, "Tablette", "1.0.0"), DeviceRole.SENTINEL, "Salon"))
            val device = repo.track("p1", "Clés", null, null)
            // Deux plages complémentaires : la journée entière, quel que soit le fuseau du poste de test.
            repo.updateSettings { it.copy(suspendFromHour = 0, suspendToHour = 23) }
            val kept =
                (0..23).count { hour ->
                    val before = api.events.size
                    sentinel.onPresenceEvent(device, PresenceEvent.Lost(T0 + hour * 3_600_000L, T0))
                    api.events.size > before
                }
            assertEquals(1, kept)
        }
}

class QualitySettingsTest {
    @Test
    fun reglagesDeQualiteAppliques() {
        val t = UserSettings(qualityGoodLatencyMs = 100, qualityGoodRssi = -50).qualityThresholds()
        assertEquals(100.0, t.goodLatencyMs)
        assertEquals(-50, t.goodRssi)
    }
}

class JournalRetentionTest {
    @Test
    fun leJournalSuitLaRetention() =
        runTest {
            val store = InMemoryLocalStore()
            store.upsertJournal(JournalRecord("vieux", null, JournalType.LOST, 1_000, modifiedMs = 1_000))
            store.upsertJournal(JournalRecord("recent", null, JournalType.LOST, 9_000, modifiedMs = 9_000))
            store.purgeBefore(5_000)
            assertEquals(listOf("recent"), store.journal().map { it.id })
        }

    @Test
    fun messageDuServeurDansLaLangueChoisie() {
        val before = L10n.english
        L10n.english = true
        assertEquals("At most 20 active links.", serverMessage("link_limit_reached"))
        L10n.english = before
    }
}
