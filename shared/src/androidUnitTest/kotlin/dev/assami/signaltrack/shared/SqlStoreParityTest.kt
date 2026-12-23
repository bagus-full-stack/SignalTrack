package dev.assami.signaltrack.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.sync.OutboxOp
import dev.assami.signaltrack.core.tracking.Observation
import dev.assami.signaltrack.db.SignalDatabase
import dev.assami.signaltrack.shared.model.AlertRuleRecord
import dev.assami.signaltrack.shared.model.AlertType
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.LineEpisodeRecord
import dev.assami.signaltrack.shared.model.LineProbeRecord
import dev.assami.signaltrack.shared.model.MinuteRecord
import dev.assami.signaltrack.shared.model.SessionNoteRecord
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.store.InMemoryLocalStore
import dev.assami.signaltrack.shared.store.LocalStore
import dev.assami.signaltrack.shared.store.sql.SqlDelightLocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** La base SQL de production doit se comporter comme la base en mémoire utilisée par les autres tests. */
class SqlStoreParityTest {
    @Test fun sameReadsAsInMemoryStore() =
        runTest {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            SignalDatabase.Schema.create(driver)
            val expected = scenario(InMemoryLocalStore())
            val actual = scenario(SqlDelightLocalStore(driver, Dispatchers.Unconfined))
            assertEquals(expected.size, actual.size)
            expected.indices.forEach { assertEquals(expected[it], actual[it], "lecture n° $it") }
        }

    private suspend fun scenario(s: LocalStore): List<Any?> {
        val out = mutableListOf<Any?>()
        val tracked = TrackedDeviceRecord("t1", "AA", "Clés", "tag", "hash", -59, 1, null, null, 2)
        s.upsertTrackedDevice(tracked)
        s.upsertTrackedDevice(tracked.copy(id = "t2", platformId = null, displayName = "Sac", deletedMs = 3))
        s.updateLastSeen("t1", 10, -61)
        out.add(s.trackedDevices())
        out.add(s.trackedDevices(includeDeleted = true).map { it.id }.sorted())
        out.add(s.trackedDevice("t1"))
        out.add(s.trackedDevice("absent"))
        out.add(s.observeTrackedDevices().first())

        s.upsertAppDevice(AppDeviceRecord("a1", Platform.IOS, DeviceRole.SENTINEL, "iPhone", "Salon", 2.0, 5, 40, true, "1.0", 6))
        out.add(s.appDevices())
        out.add(s.observeAppDevices().first())

        s.upsertAlertRule(AlertRuleRecord("r1", "t1", AlertType.LOSS, null, 60, true, 7))
        out.add(s.alertRules())
        out.add(s.observeAlertRules().first())

        s.upsertJournal(JournalRecord("j1", "t1", JournalType.LOST, 100, mapOf("k" to "v"), 100))
        s.upsertJournal(JournalRecord("j2", null, JournalType.LINE_OUTAGE, 5_000, emptyMap(), 5_000))
        out.add(s.journal().sortedBy { it.id })
        out.add(s.observeJournal(1).first())

        s.upsertSessionNote(SessionNoteRecord("n1", "t1", 1, 2, "note", 3))
        out.add(s.sessionNotes())
        out.add(s.observeSessionNotes("t1").first())

        s.insertMeasurements(listOf(Measurement("t1", 100, -60, -61.0), Measurement("t1", 9_000, -50, -52.0)))
        out.add(s.measurements("t1", 0, 10_000))
        out.add(s.observeMeasurements("t1", 200).first())

        val minutes = listOf(MinuteRecord("t1", 0, -60.0, -70, -50, 4), MinuteRecord("t1", 60_000, -62.0, -70, -55, 2))
        s.upsertMinutes(minutes)
        out.add(s.minutes("t1", 0, 100_000))
        s.markMinutesUploaded(listOf(minutes[0]))
        out.add(s.pendingMinutes(10))

        s.upsertSighting(SightingRecord("t1", "a1", 4_000, -58.0, 2))
        out.add(s.sightings("t1"))
        out.add(s.observeSightings().first())

        s.insertProbe(LineProbeRecord("p1", "a1", 100, 20.0, 0.0, 1.0, "wifi", -50, null))
        s.insertProbe(LineProbeRecord("p2", "a1", 8_000, null, 100.0, null, "wifi", null, false))
        out.add(s.probes(0, 10_000))
        out.add(s.observeProbes(200).first())
        s.markProbesUploaded(listOf("p1"))
        out.add(s.pendingProbes(10).map { it.id })

        s.upsertLineEpisode(LineEpisodeRecord("e1", "a1", "outage", "local", 1, null, 2))
        out.add(s.lineEpisodes())

        s.saveObservations(listOf(Observation("f", 1, 2, 3, alertedAtMs = 4, lastContextId = 5)))
        out.add(s.observations())

        out.add(s.settings())
        s.saveSettings(UserSettings(roomMarginDb = 9, language = "en", modifiedMs = 11))
        out.add(s.settings())
        out.add(s.observeSettings().first())

        out.add(s.syncCursor("x"))
        s.saveSyncCursor("x", "ts", "id")
        out.add(s.syncCursor("x"))

        s.putMeta("m", "1")
        out.add(s.meta("m"))
        s.putMeta("m", null)
        out.add(s.meta("m"))

        s.enqueue("tracked_device", "t1", OutboxOp.UPSERT, "{}", 1)
        s.enqueue("tracked_device", "t2", OutboxOp.DELETE, "{}", 2)
        val queued = s.outbox()
        out.add(queued.map { listOf(it.table, it.rowId, it.op, it.payload, it.createdMs, it.attempts) })
        s.bumpOutboxAttempts(listOf(queued[0].id))
        s.removeOutbox(listOf(queued[1].id))
        out.add(s.outbox().map { it.rowId to it.attempts })

        s.purgeBefore(1_000)
        out.add(s.measurements("t1", 0, 10_000))
        out.add(s.journal().map { it.id })
        out.add(s.probes(0, 10_000).map { it.id })

        s.wipe()
        out.add(s.trackedDevices(includeDeleted = true))
        out.add(s.outbox())
        out.add(s.settings())
        return out
    }
}
