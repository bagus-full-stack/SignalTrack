package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.alerts.QuietHours
import dev.assami.signaltrack.core.signal.FilterKind
import dev.assami.signaltrack.shared.model.AlertType
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.LineProbeRecord
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.remote.BackendException
import dev.assami.signaltrack.shared.store.InMemoryLocalStore
import dev.assami.signaltrack.shared.store.Repository
import dev.assami.signaltrack.shared.sync.Codecs
import dev.assami.signaltrack.shared.sync.Codecs.str
import dev.assami.signaltrack.shared.sync.SyncEngine
import dev.assami.signaltrack.shared.util.IsoTime
import dev.assami.signaltrack.shared.util.SemVer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IsoTimeTest {
    @Test fun parsesPostgrestFormats() {
        assertEquals(T0, IsoTime.parse("2026-12-19T00:00:00Z"))
        assertEquals(T0 + 123, IsoTime.parse("2026-12-19T00:00:00.123456+00:00"))
        assertEquals(T0, IsoTime.parse("2026-12-19T01:00:00+01:00"))
        assertEquals(T0, IsoTime.parse("2026-12-18 19:30:00-04:30"))
        assertNull(IsoTime.parse("hier"))
        assertNull(IsoTime.parse("2026-13-01T00:00:00Z"))
    }

    @Test fun roundTrips() {
        // La dernière valeur est le 29/02/2000.
        for (v in listOf(0L, T0, T0 + 59_999, 951_782_400_000L)) assertEquals(v, IsoTime.parse(IsoTime.format(v)))
    }

    @Test fun comparesVersions() {
        assertTrue(SemVer.isBelow("1.0.9", "1.1.0"))
        assertTrue(!SemVer.isBelow("1.10.0", "1.9.3"))
        assertEquals(0, SemVer.compare("2.0", "2.0.0"))
    }
}

class CodecsTest {
    @Test fun settingsRoundTripAndClamp() {
        val s =
            UserSettings(
                filterKind = FilterKind.KALMAN,
                quietHours = QuietHours(1320, 420),
                lossDelaySeconds = 90,
                discreetNotifications = true,
                fingerprintSalt = "0123456789abcdef0123",
                modifiedMs = T0,
            )
        val back = Codecs.decodeSettings(Codecs.encodeSettings(s))
        assertEquals(s, back)
        val weird =
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"data":{"loss_delay_s":5,"retention_days":9999,"theme":"neon","quiet_start":10},"modified_at":"2026-12-19T00:00:00Z"}""",
            ) as kotlinx.serialization.json.JsonObject
        val d = Codecs.decodeSettings(weird)
        assertEquals(10, d.lossDelaySeconds)
        assertEquals(365, d.retentionDays)
        assertNull(d.quietHours)
    }

    @Test fun trackedDeviceNeverCarriesBleAddress() =
        runTest {
            val repo = Repository(InMemoryLocalStore(), FakeClock(), SeqIds())
            val r = repo.track("AA:BB:CC:DD:EE:FF", "Clés", null, "f".repeat(64))
            val json = Codecs.encodeTracked(r).toString()
            assertTrue("AA:BB" !in json)
            val back = Codecs.decodeTracked(Codecs.encodeTracked(r), r)
            assertEquals(r, back)
            val fromOtherPhone = Codecs.decodeTracked(Codecs.encodeTracked(r), null)
            assertNull(fromOtherPhone.platformId)
        }

    @Test fun journalDetailIsLimited() =
        runTest {
            val repo = Repository(InMemoryLocalStore(), FakeClock(), SeqIds())
            val big = (1..100).associate { "k$it" to "v".repeat(300) }
            val j = repo.log(JournalType.LOST, null, T0, big)
            assertTrue(Codecs.encodeJournal(j).toString().length < 2048)
            assertEquals(j.copy(), Codecs.decodeJournal(Codecs.encodeJournal(j)))
        }
}

class RepositoryTest {
    @Test fun guestModeDoesNotEnqueue() =
        runTest {
            val store = InMemoryLocalStore()
            val repo = Repository(store, FakeClock(), SeqIds())
            repo.track("p1", "Clés", null, null)
            assertTrue(store.outbox().isEmpty())
        }

    @Test fun trackIsIdempotentByAddressOrFingerprint() =
        runTest {
            val store = InMemoryLocalStore()
            val repo = Repository(store, FakeClock(), SeqIds()) { true }
            val a = repo.track("p1", "Clés", "Mes clés", "a".repeat(64))
            val b = repo.track("p2", "Clés", null, "a".repeat(64)) // adresse privée changée, même empreinte
            assertEquals(a.id, b.id)
            assertEquals("p2", store.trackedDevice(a.id)!!.platformId)
            assertEquals("Mes clés", b.displayName)
            assertEquals(1, store.trackedDevices().size)
        }

    @Test fun rulesAreUniquePerTypeAndValidated() =
        runTest {
            val store = InMemoryLocalStore()
            val repo = Repository(store, FakeClock(), SeqIds()) { true }
            val d = repo.track("p1", "Clés", null, null)
            val r1 = repo.setLossRule(d.id, 5)
            val r2 = repo.setLossRule(d.id, 120)
            assertEquals(r1.id, r2.id)
            assertEquals(120, r2.lossDelaySeconds)
            assertEquals(10, r1.lossDelaySeconds)
            repo.setThresholdRule(d.id, -200)
            assertEquals(-110, store.alertRules().first { it.type == AlertType.THRESHOLD }.thresholdDbm)
            repo.untrack(d.id)
            assertTrue(store.alertRules().isEmpty())
            assertTrue(store.trackedDevices().isEmpty())
        }
}

class SyncEngineTest {
    private class Phone(
        server: FakeServer,
        val clock: FakeClock,
        prefix: String,
    ) {
        val store = InMemoryLocalStore()
        val repo = Repository(store, clock, SeqIds(prefix)) { true }
        val sync = SyncEngine(store, server.remote(), clock)
    }

    @Test fun deletedJournalLineStaysFindable() =
        runTest {
            val store = InMemoryLocalStore()
            val line = JournalRecord("j1", null, JournalType.LOST, 1, emptyMap(), 1, deletedMs = 2)
            store.upsertJournal(line)
            assertNotNull(store.journalById("j1"))
        }

    @Test fun rowWrittenBeforeTheCursorIsStillPulled() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            val b = Phone(server, clock, "bbbbbbbb-0000-4000-8000-")
            a.repo.track("macA", "Clés", null, "c".repeat(64))
            a.sync.syncOnce()
            b.sync.syncOnce()
            // Écriture plus lente d'un autre téléphone : visible après la lecture, datée un peu avant.
            val late = a.repo.track("macB", "Sac", null, "d".repeat(64))
            a.sync.syncOnce()
            val rows = server.tables.getValue("tracked_device")
            val row = rows.getValue(late.id)
            val newest = rows.values.filter { it.str("id") != late.id }.maxOf { IsoTime.parse(it.str("updated_at")!!)!! }
            rows[late.id] = JsonObject(row + ("updated_at" to JsonPrimitive(IsoTime.format(newest - 3_000))))
            b.sync.syncOnce()
            assertNotNull(b.store.trackedDevice(late.id))
        }

    @Test fun twoPhonesConverge() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            val b = Phone(server, clock, "bbbbbbbb-0000-4000-8000-")
            val dev = a.repo.track("macA", "Clés", null, "c".repeat(64))
            a.repo.setLossRule(dev.id, 60)
            a.repo.updateSettings { it.copy(discreetNotifications = true) }
            a.sync.syncOnce()
            assertTrue(a.store.outbox().isEmpty())
            b.sync.syncOnce()
            val onB = b.store.trackedDevice(dev.id)
            assertNotNull(onB)
            assertNull(onB!!.platformId)
            assertEquals(1, b.store.alertRules().size)
            assertTrue(b.store.settings().discreetNotifications)

            // Modifications concurrentes : la plus récente gagne partout.
            clock.advance(1_000)
            a.repo.rename(dev.id, "Clés maison")
            clock.advance(1_000)
            b.repo.rename(dev.id, "Clés voiture")
            a.sync.syncOnce()
            b.sync.syncOnce()
            a.sync.syncOnce()
            assertEquals("Clés voiture", a.store.trackedDevice(dev.id)!!.displayName)
            assertEquals("Clés voiture", b.store.trackedDevice(dev.id)!!.displayName)
            // Le champ local est conservé sur le téléphone d'origine.
            assertEquals("macA", a.store.trackedDevice(dev.id)!!.platformId)

            // Suppression propagée.
            clock.advance(1_000)
            b.repo.untrack(dev.id)
            b.sync.syncOnce()
            a.sync.syncOnce()
            assertTrue(a.store.trackedDevices().isEmpty())
            assertTrue(a.store.alertRules().isEmpty())
        }

    @Test fun clockInTheFutureCannotWinForever() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            val b = Phone(server, clock, "bbbbbbbb-0000-4000-8000-")
            val dev = a.repo.track("m", "X", null, null)
            a.sync.syncOnce()
            b.sync.syncOnce()
            val skewed = FakeClock(clock.now + 86_400_000) // téléphone avec un jour d'avance
            val c = Repository(a.store, skewed, SeqIds()) { true }
            c.rename(dev.id, "Futur")
            a.sync.syncOnce()
            clock.advance(10_000)
            b.repo.rename(dev.id, "Présent")
            b.sync.syncOnce()
            a.sync.syncOnce()
            assertEquals("Présent", a.store.trackedDevice(dev.id)!!.displayName)
        }

    @Test fun retryableErrorKeepsOutboxAndBacksOff() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            a.repo.track("m", "X", null, null)
            server.failNext = BackendException(503, "unavailable", "indisponible")
            assertFailsWith<BackendException> { a.sync.syncOnce() }
            assertEquals(1, a.store.outbox().size)
            assertEquals(1_000, a.sync.nextRetryDelayMs())
            a.sync.syncOnce()
            assertTrue(a.store.outbox().isEmpty())
            assertEquals(0, a.sync.nextRetryDelayMs())
        }

    @Test fun rejectedRowDoesNotBlockQueue() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            a.repo.track("m", "X", null, null)
            server.failNext = BackendException(400, "check_violation", "contrainte")
            a.sync.syncOnce()
            assertTrue(a.store.outbox().isEmpty())
        }

    @Test fun authErrorKeepsOutbox() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            a.repo.track("m", "X", null, null)
            server.failNext = BackendException(401, "unauthorized", "session")
            assertFailsWith<BackendException> { a.sync.syncOnce() }
            assertEquals(1, a.store.outbox().size)
        }

    @Test fun rejectedRowDoesNotDropItsBatch() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            val bad = a.repo.track("m1", "A", null, null)
            val good = a.repo.track("m2", "B", null, null)
            server.rejectId = bad.id
            a.sync.syncOnce()
            assertEquals(setOf(good.id), server.tables.getValue("tracked_device").keys)
            assertTrue(a.store.outbox().isEmpty())
        }

    @Test fun rejectedProbeDoesNotBlockSync() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            for (id in listOf("bad", "good")) {
                a.store.insertProbe(LineProbeRecord(id, "d", clock.now, 20.0, 0.0, 1.0, "wifi", null, true))
            }
            server.rejectId = "bad"
            a.sync.syncOnce()
            assertEquals(listOf("good"), server.upserts.getValue("line_probe").map { it.str("id") })
            assertTrue(a.store.pendingProbes(10).isEmpty())
        }

    @Test fun forbiddenRowIsKeptWithoutBlockingTheQueue() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            val bad = a.repo.track("m1", "A", null, null)
            val good = a.repo.track("m2", "B", null, null)
            a.repo.setLossRule(good.id, 60)
            for (id in listOf(bad.id, "good")) {
                a.store.insertProbe(LineProbeRecord(id, "d", clock.now, 20.0, 0.0, 1.0, "wifi", null, true))
            }
            server.rejectId = bad.id
            server.rejectStatus = 403
            assertFailsWith<BackendException> { a.sync.syncOnce() }
            assertEquals(setOf(good.id), server.tables.getValue("tracked_device").keys)
            assertEquals(1, server.tables.getValue("alert_rule").size)
            assertEquals(listOf(bad.id), a.store.outbox().map { it.rowId })
            assertEquals(listOf(bad.id), a.store.pendingProbes(10).map { it.id })
            assertEquals(listOf("good"), server.upserts.getValue("line_probe").map { it.str("id") })
        }

    @Test fun minutesUploadedOnlyForKnownDevices() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            val d = a.repo.track("m", "X", null, null)
            a.store.upsertMinutes(
                listOf(
                    dev.assami.signaltrack.shared.model
                        .MinuteRecord(d.id, T0, -60.0, -62, -58, 10),
                    dev.assami.signaltrack.shared.model
                        .MinuteRecord("supprimé", T0, -60.0, -62, -58, 10),
                ),
            )
            val report = a.sync.syncOnce()
            assertEquals(1, report.uploadedMinutes)
            assertEquals(1, server.upserts["measurement_minute"]!!.size)
            assertTrue(a.store.pendingMinutes(10).isEmpty())
        }

    @Test fun pagesWithSameTimestampAreNotLost() =
        runTest {
            val clock = FakeClock()
            val server = FakeServer(clock)
            val a = Phone(server, clock, "aaaaaaaa-0000-4000-8000-")
            repeat(1_203) { a.repo.log(JournalType.WIFI_CHANGED, null, T0 + it) }
            a.sync.syncOnce()
            val b = Phone(server, clock, "bbbbbbbb-0000-4000-8000-")
            b.sync.syncOnce()
            assertEquals(1_203, b.store.journal().size)
        }
}
