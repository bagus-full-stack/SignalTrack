package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.core.presence.PresenceState
import dev.assami.signaltrack.core.rooms.Confidence
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.tracking.TrackerConfig
import dev.assami.signaltrack.core.wifi.AdviceKind
import dev.assami.signaltrack.shared.engine.ExportFormat
import dev.assami.signaltrack.shared.engine.ExportService
import dev.assami.signaltrack.shared.engine.LineMonitorService
import dev.assami.signaltrack.shared.engine.PushHandler
import dev.assami.signaltrack.shared.engine.RoomService
import dev.assami.signaltrack.shared.engine.SentinelCoordinator
import dev.assami.signaltrack.shared.engine.TrackingEngine
import dev.assami.signaltrack.shared.engine.UnknownDeviceService
import dev.assami.signaltrack.shared.engine.WifiAssistantService
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.remote.BackendException
import dev.assami.signaltrack.shared.store.InMemoryLocalStore
import dev.assami.signaltrack.shared.store.Repository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackingEngineTest {
    private val clock = FakeClock()
    private val store = InMemoryLocalStore()
    private val repo = Repository(store, clock, SeqIds())
    private val notifier = RecordingNotifier()
    private val engine = TrackingEngine(repo, clock, notifier)

    @Test
    fun aLossSurvivesARestart() =
        runTest {
            val d = repo.track("p1", "Clés", null, null)
            val first = TrackingEngine(repo, clock, notifier)
            first.reload()
            first.onAdvertisement(ad("p1", -60, clock.now))
            first.onTick(clock.now + 70_000)
            clock.advance(120_000)

            val second = TrackingEngine(repo, clock, notifier)
            second.reload()
            assertEquals(PresenceState.LOST, second.liveDevice(d.id)!!.presence)
            second.onTick(clock.now)
            second.onAdvertisement(ad("p1", -60, clock.now))

            assertEquals(listOf(JournalType.LOST, JournalType.RECOVERED), store.journal().sortedBy { it.occurredMs }.map { it.type })
        }

    @Test fun samplesAtMostOncePerSecondAndAggregatesMinutes() =
        runTest {
            val d = repo.track("p1", "Clés", null, null)
            engine.reload()
            repeat(240) { i ->
                engine.onAdvertisement(ad("p1", -60 - (i % 3), clock.now))
                clock.advance(250)
            }
            engine.onTick(clock.now + 70_000)
            val m = store.measurements(d.id, 0, Long.MAX_VALUE)
            assertEquals(60, m.size)
            val minutes = store.minutes(d.id, 0, Long.MAX_VALUE)
            assertEquals(1, minutes.size)
            assertEquals(60, minutes[0].samples)
            assertTrue(minutes[0].rssiMin <= minutes[0].rssiMax)
            val live =
                engine.state.value.tracked
                    .single()
            // 70 s sans annonce : délai de perte par défaut (60 s) dépassé.
            assertEquals(PresenceState.LOST, live.presence)
            assertEquals(clock.now - 250, live.lastSeenMs)
        }

    @Test fun lossCreatesJournalAndNotificationOnlyWithRule() =
        runTest {
            val withRule = repo.track("p1", "Clés", null, null)
            val noRule = repo.track("p2", "Casque", null, null)
            repo.setLossRule(withRule.id, 30)
            repo.setLossRule(noRule.id, 30)
            repo.setLossRule(noRule.id, 30, enabled = false)
            engine.reload()
            engine.onAdvertisement(ad("p1", -60, clock.now))
            engine.onAdvertisement(ad("p2", -60, clock.now))
            for (s in 1..70) engine.onTick(clock.now + s * 1_000L)
            val lost = store.journal().filter { it.type == JournalType.LOST }
            assertEquals(2, lost.size)
            assertEquals(listOf(NotificationKind.LOST), notifier.shown.map { it.kind })
            assertEquals(ProximityLevel.OUT_OF_RANGE, engine.liveDevice(withRule.id)!!.proximity)
            // Retour à portée.
            clock.advance(71_000)
            engine.onAdvertisement(ad("p1", -55, clock.now))
            assertTrue(store.journal().any { it.type == JournalType.RECOVERED })
        }

    @Test fun quietHoursSilenceButStillLog() =
        runTest {
            val d = repo.track("p1", "Clés", null, null)
            repo.setLossRule(d.id, 10)
            repo.updateSettings {
                it.copy(
                    quietHours =
                        dev.assami.signaltrack.core.alerts
                            .QuietHours(0, 1439),
                )
            }
            engine.reload()
            engine.onAdvertisement(ad("p1", -60, clock.now))
            for (s in 1..15) engine.onTick(clock.now + s * 1_000L)
            assertTrue(notifier.shown.isEmpty())
            assertEquals(1, store.journal().count { it.type == JournalType.LOST })
        }

    @Test fun burstOfAdvertisementsPublishesOnce() =
        runTest {
            engine.onAdvertisement(ad("p1", -60, clock.now))
            engine.onAdvertisement(ad("p2", -60, clock.now + 100))
            assertEquals(1, engine.state.value.nearby.size)
            engine.onTick(clock.now + 1_000)
            assertEquals(2, engine.state.value.nearby.size)
            // Le tri choisi s'applique tout de suite, sans attendre la prochaine publication.
            for (order in SortOrder.entries) {
                engine.setFilter(DeviceFilter(), order)
                assertEquals(2, engine.state.value.nearby.size)
            }
        }

    @Test fun trackFromScanUsesSharedSalt() =
        runTest {
            engine.onAdvertisement(ad("p9", -50, clock.now, "Montre"))
            val scanned =
                engine.state.value.nearby
                    .single()
            val r = engine.track(scanned, "Ma montre")
            assertEquals("Ma montre", r.displayName)
            assertEquals(64, r.fingerprintHash!!.length)
            assertNotNull(store.settings().fingerprintSalt)
            assertEquals(1, engine.state.value.tracked.size)
        }
}

class SentinelCoordinatorTest {
    private val clock = FakeClock()
    private val store = InMemoryLocalStore()
    private val repo = Repository(store, clock, SeqIds()) { true }
    private val api = FakeApi()
    private val server = FakeServer(clock)
    private val info = FakeInfo()
    private var signedIn = true
    private val sentinel = SentinelCoordinator(repo, api, server.remote(), clock, info, { signedIn })

    private suspend fun setup(): Pair<AppDeviceRecord, dev.assami.signaltrack.shared.model.TrackedDeviceRecord> {
        val me = repo.setRole(repo.thisDevice(Platform.ANDROID, "Tablette", "1.0.0"), DeviceRole.SENTINEL, "Salon")
        sentinel.bind(me)
        return me to repo.track("p1", "Clés", null, null)
    }

    @Test fun lossIsSentWithIdempotencyKey() =
        runTest {
            val (me, d) = setup()
            sentinel.onPresenceEvent(
                d,
                dev.assami.signaltrack.core.presence.PresenceEvent
                    .Lost(T0 + 60_000, T0),
            )
            sentinel.onPresenceEvent(
                d,
                dev.assami.signaltrack.core.presence.PresenceEvent
                    .Lost(T0 + 60_000, T0),
            )
            assertEquals(2, api.events.size) // même clé : le serveur dédoublonne (unique user_id + clé)
            assertEquals(api.events[0][0], api.events[1][0])
            assertTrue(api.events[0][0]!!.startsWith(me.id))
            assertEquals("lost", api.events[0][2])
        }

    @Test fun offlineEventsAreQueuedAndRetried() =
        runTest {
            val (_, d) = setup()
            api.eventError = BackendException(0, "network", "hors ligne")
            sentinel.onPresenceEvent(
                d,
                dev.assami.signaltrack.core.presence.PresenceEvent
                    .Recovered(T0, 1000),
            )
            assertEquals(1, sentinel.state.value.pendingEvents)
            api.eventError = null
            sentinel.flushEvents()
            assertEquals(0, sentinel.state.value.pendingEvents)
            assertEquals("recovered", api.events.single()[2])
        }

    @Test fun permanentErrorsAreDropped() =
        runTest {
            val (_, d) = setup()
            api.eventError = BackendException(404, "device_not_found", "Appareil inconnu")
            sentinel.onPresenceEvent(
                d,
                dev.assami.signaltrack.core.presence.PresenceEvent
                    .Lost(T0, T0),
            )
            assertEquals(0, sentinel.state.value.pendingEvents)
        }

    @Test fun receiverSendsNothing() =
        runTest {
            val me = repo.thisDevice(Platform.ANDROID, "Téléphone", "1.0.0")
            sentinel.bind(me)
            val d = repo.track("p1", "Clés", null, null)
            sentinel.onPresenceEvent(
                d,
                dev.assami.signaltrack.core.presence.PresenceEvent
                    .Lost(T0, T0),
            )
            assertTrue(api.events.isEmpty())
        }

    @Test fun heartbeatBatteryAndSightings() =
        runTest {
            val (_, d) = setup()
            sentinel.onSeen(d, -60.0, ProximityLevel.CLOSE, clock.now)
            sentinel.onSeen(d, -61.0, ProximityLevel.CLOSE, clock.now + 5_000) // ignoré : moins de 30 s
            info.battery = 15
            info.charging = false
            sentinel.onMinute()
            assertEquals(listOf<Int?>(15), api.heartbeats)
            assertTrue(api.events.any { it[2] == "low_battery" })
            assertEquals(1, server.upserts["device_sighting"]!!.size)
            assertEquals(1, store.sightings(d.id).size)
            sentinel.onMinute() // pas de nouvel épisode de batterie, pas de battement avant 5 min
            assertEquals(1, api.events.count { it[2] == "low_battery" })
            assertEquals(1, api.heartbeats.size)
        }
}

class LineMonitorServiceTest {
    @Test fun outageThenRestoreNotifiesOnce() =
        runTest {
            val clock = FakeClock()
            val store = InMemoryLocalStore()
            val repo = Repository(store, clock, SeqIds())
            repo.updateSettings { it.copy(lineMonitoring = true, lineIntervalMinutes = 15) }
            val prober = FakeProber()
            val notifier = RecordingNotifier()
            val events = mutableListOf<Boolean>()
            val svc =
                LineMonitorService(
                    repo,
                    prober,
                    FakeWifi(),
                    clock,
                    SeqIds("eeeeeeee-0000-4000-8000-"),
                    notifier,
                    { "11111111-0000-4000-8000-000000000001" },
                    { ProbeTarget("example.org") },
                    { o, _ -> events += o },
                )
            repeat(4) {
                svc.runOnce()
                clock.advance(15 * 60_000L)
            }
            prober.next = { t -> if (t == ProbeTarget.CONTROL) ProbeResult.of(listOf(null, null)) else ProbeResult.of(List(5) { null }) }
            svc.runOnce()
            clock.advance(15 * 60_000L)
            svc.runOnce()
            clock.advance(15 * 60_000L)
            assertNotNull(svc.state.value.openOutageSinceMs)
            assertEquals(false, store.probes(0, Long.MAX_VALUE).last().controlReachable)
            prober.next = { ProbeResult.of(listOf(20.0, 21.0, 22.0, 20.0, 21.0)) }
            svc.runOnce()
            assertNull(svc.state.value.openOutageSinceMs)
            assertEquals(listOf(NotificationKind.LINE_OUTAGE, NotificationKind.LINE_RESTORED), notifier.shown.map { it.kind })
            assertEquals(listOf(true, false), events)
            assertTrue(store.lineEpisodes().any { it.kind == "outage" && it.endedMs != null })
            val report = svc.report(T0, clock.now)
            assertEquals(1, report.outages)
            assertTrue(svc.monthlyBudgetBytes(15) > 0)
        }
}

class UnknownDeviceServiceTest {
    @Test fun alertsWhenADeviceFollowsAcrossPlaces() =
        runTest {
            val clock = FakeClock()
            val store = InMemoryLocalStore()
            val repo = Repository(store, clock, SeqIds())
            repo.updateSettings { it.copy(unknownDeviceAlerts = true) }
            val wifi = FakeWifi()
            val notifier = RecordingNotifier()
            val svc = UnknownDeviceService(repo, clock, notifier, wifi, { "sel-du-telephone" }, TrackerConfig())
            repo.track("mine", "Mes écouteurs", null, null)
            svc.evaluate()
            for (minute in 0..40) {
                // Nouveau lieu toutes les 10 minutes (autre Wi-Fi) ; « tag » nous suit partout.
                wifi.network = WifiNetwork("Lieu ${minute / 10}", "bssid-${minute / 10}", -60, 2412)
                svc.onAdvertisement(ad("tag", -70, clock.now, null))
                svc.onAdvertisement(ad("mine", -50, clock.now, null))
                svc.onAdvertisement(ad("local-${minute / 10}", -80, clock.now, null))
                svc.evaluate()
                clock.advance(60_000)
            }
            assertEquals(1, notifier.shown.count { it.kind == NotificationKind.UNKNOWN_DEVICE })
            val alert = svc.alerts.value.single()
            assertEquals("tag", alert.platformId)
            svc.markKnown(alert.observation.fingerprint)
            assertTrue(svc.alerts.value.isEmpty())
            assertTrue(store.journal().any { it.type == JournalType.UNKNOWN_DEVICE })
        }

    @Test fun disabledByDefault() =
        runTest {
            val clock = FakeClock()
            val repo = Repository(InMemoryLocalStore(), clock, SeqIds())
            val svc = UnknownDeviceService(repo, clock, RecordingNotifier(), FakeWifi(), { "s" })
            svc.evaluate()
            svc.onAdvertisement(ad("tag", -70, clock.now))
            svc.evaluate()
            assertTrue(repo.store.observations().isEmpty())
        }
}

class OtherServicesTest {
    @Test fun roomEstimateAndLastSeen() =
        runTest {
            val clock = FakeClock()
            val repo = Repository(InMemoryLocalStore(), clock, SeqIds())
            val d = repo.track("p", "Clés", null, null)
            val phones =
                listOf(
                    AppDeviceRecord("s1", Platform.ANDROID, DeviceRole.SENTINEL, "Tablette", "Salon", modifiedMs = T0),
                    AppDeviceRecord("s2", Platform.ANDROID, DeviceRole.SENTINEL, "Vieux tel", "Cuisine", modifiedMs = T0),
                    AppDeviceRecord("s3", Platform.IOS, DeviceRole.SENTINEL, "iPad", "Bureau", modifiedMs = T0),
                )
            val sightings =
                listOf(
                    SightingRecord(d.id, "s1", T0 - 5_000, -50.0, 1),
                    SightingRecord(d.id, "s2", T0 - 4_000, -75.0, 2),
                    SightingRecord(d.id, "s3", T0 - 3_000, -80.0, 2),
                )
            val w = RoomService().whereabouts(listOf(d.copy(lastSeenMs = null)), sightings, phones, null, T0).single()
            assertEquals("Salon", w.estimate.room)
            assertEquals(Confidence.HIGH, w.estimate.confidence)
            assertEquals("iPad", w.lastSeenBy)
            assertEquals("Bureau", w.lastSeenRoom)
        }

    @Test fun wifiAssistantComparesBeforeAfter() =
        runTest {
            val clock = FakeClock()
            val repo = Repository(InMemoryLocalStore(), clock, SeqIds())
            val wifi =
                FakeWifi(
                    WifiNetwork("Maison", "aa", -82, 2437),
                    listOf(
                        WifiNetwork("Maison", "aa", -82, 2437),
                        WifiNetwork("A", "b", -50, 2437),
                        WifiNetwork("B", "c", -55, 2437),
                        WifiNetwork("C", "d", -60, 2437),
                        WifiNetwork("D", "e", -65, 2442),
                    ),
                )
            val prober = FakeProber()
            val svc = WifiAssistantService(wifi, prober, repo, clock, { ProbeTarget("x") })
            val first = svc.diagnose()
            assertTrue(first.advice.isNotEmpty())
            assertTrue(first.advice.any { it.kind == AdviceKind.MOVE_CLOSER || it.kind == AdviceKind.CHANGE_CHANNEL })
            svc.startComparison()
            wifi.network = WifiNetwork("Maison", "aa", -60, 2437)
            svc.diagnose()
            assertTrue(
                svc.state.value.comparison!!
                    .contains("+22 dB"),
            )
            svc.sample()
            wifi.network = WifiNetwork("Autre", "zz", -50, 5180)
            svc.sample()
            assertTrue(repo.store.journal().any { it.type == JournalType.WIFI_CHANGED })
        }

    @Test fun pushIsAcknowledged() =
        runTest {
            val api = FakeApi()
            val notifier = RecordingNotifier()
            val handler = PushHandler(api, notifier, FakeClock())
            assertTrue(
                handler.onMessage(
                    mapOf("type" to "lost", "notification_id" to "n1", "occurred_at" to "2026-12-19T00:00:00Z"),
                    "Appareil hors de portée",
                    "…",
                    showLocally = true,
                ),
            )
            assertEquals(listOf("n1"), api.acks)
            assertEquals(NotificationKind.LOST, notifier.shown.single().kind)
            assertTrue(!handler.onMessage(mapOf("foo" to "bar"), null, null, true))
        }

    @Test fun exportsAndShareLink() =
        runTest {
            val clock = FakeClock()
            val store = InMemoryLocalStore()
            val repo = Repository(store, clock, SeqIds())
            val d = repo.track("p", "Clés; =cmd", null, null)
            store.insertMeasurements(
                (0 until 10).map {
                    dev.assami.signaltrack.core.model
                        .Measurement(d.id, T0 + it * 1000L, -60 - it, -60.0 - it)
                },
            )
            var shared: String? = null
            val api = FakeApi()
            val svc =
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
                            shared = fileName
                        }
                    },
                    object : PdfRenderer {
                        override suspend fun render(
                            title: String,
                            lines: List<String>,
                            chart: List<Double>,
                            unit: String,
                        ) = lines.joinToString("\n").encodeToByteArray()
                    },
                    api,
                    { "11111111-1111-4111-8111-111111111111" },
                )
            val csv = svc.build(d.id, T0, T0 + 60_000, ExportFormat.CSV)!!
            assertEquals(
                11,
                csv.bytes
                    .decodeToString()
                    .trim()
                    .lines()
                    .size,
            )
            assertTrue(csv.name.endsWith(".csv"))
            val pdf = svc.build(d.id, T0, T0 + 60_000, ExportFormat.PDF)!!
            assertTrue(pdf.bytes.decodeToString().contains("Mesures : 10"))
            svc.share(csv)
            assertEquals(csv.name, shared)
            val link = svc.createLink(csv)
            assertTrue(api.uploads.single().startsWith("11111111-1111-4111-8111-111111111111/"))
            assertTrue(link.url.endsWith("7d"))
        }
}
