package dev.assami.signaltrack.shared.store.sql

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.db.SqlDriver
import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.sync.OutboxEntry
import dev.assami.signaltrack.core.sync.OutboxOp
import dev.assami.signaltrack.core.tracking.Observation
import dev.assami.signaltrack.core.tracking.ObservationStatus
import dev.assami.signaltrack.db.Alert_rule
import dev.assami.signaltrack.db.App_device
import dev.assami.signaltrack.db.Journal_event
import dev.assami.signaltrack.db.Line_episode
import dev.assami.signaltrack.db.Line_probe
import dev.assami.signaltrack.db.Measurement_minute
import dev.assami.signaltrack.db.Session_note
import dev.assami.signaltrack.db.Sighting
import dev.assami.signaltrack.db.SignalDatabase
import dev.assami.signaltrack.db.Tracked_device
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
import dev.assami.signaltrack.shared.store.LocalStore
import dev.assami.signaltrack.shared.sync.Codecs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Base locale SQLDelight. Le pilote est créé par la plateforme avec SQLCipher
 * (clé de 256 bits tirée au premier lancement et rangée dans le Keystore / la Keychain).
 */
@Suppress("TooManyFunctions")
class SqlDelightLocalStore(
    driver: SqlDriver,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : LocalStore {
    private val db = SignalDatabase(driver)
    private val q = db.signalQueries
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun <T> io(block: () -> T): T = withContext(io) { block() }

    private fun Boolean?.toLong(): Long? = this?.let { if (it) 1L else 0L }

    // --- conversions --------------------------------------------------------------------------
    private fun Tracked_device.toRecord() =
        TrackedDeviceRecord(
            id,
            platform_id,
            display_name,
            detected_name,
            fingerprint_hash,
            rssi_at_one_meter?.toInt(),
            first_seen_ms,
            last_seen_ms,
            last_rssi?.toInt(),
            modified_ms,
            deleted_ms,
        )

    private fun TrackedDeviceRecord.toRow() =
        Tracked_device(
            id,
            platformId,
            displayName,
            detectedName,
            fingerprintHash,
            rssiAtOneMeter?.toLong(),
            firstSeenMs,
            lastSeenMs,
            lastRssi?.toLong(),
            modifiedMs,
            deletedMs,
        )

    private fun App_device.toRecord() =
        AppDeviceRecord(
            id,
            if (platform == "ios") Platform.IOS else Platform.ANDROID,
            if (role == "sentinel") DeviceRole.SENTINEL else DeviceRole.RECEIVER,
            name,
            room,
            room_offset_db,
            last_heartbeat_ms,
            battery_percent?.toInt(),
            charging?.let { it == 1L },
            app_version,
            modified_ms,
            deleted_ms,
        )

    private fun AppDeviceRecord.toRow() =
        App_device(
            id,
            platform.name.lowercase(),
            role.name.lowercase(),
            name,
            room,
            roomOffsetDb,
            lastHeartbeatMs,
            batteryPercent?.toLong(),
            charging.toLong(),
            appVersion,
            modifiedMs,
            deletedMs,
        )

    private fun Alert_rule.toRecord() =
        AlertRuleRecord(
            id,
            device_id,
            if (type == "loss") AlertType.LOSS else AlertType.THRESHOLD,
            threshold_dbm?.toInt(),
            loss_delay_s?.toInt(),
            enabled == 1L,
            modified_ms,
            deleted_ms,
        )

    private fun AlertRuleRecord.toRow() =
        Alert_rule(
            id,
            deviceId,
            type.api,
            thresholdDbm?.toLong(),
            lossDelaySeconds?.toLong(),
            if (enabled) 1 else 0,
            modifiedMs,
            deletedMs,
        )

    private fun Journal_event.toRecord(): JournalRecord? {
        val t = JournalType.fromApi(type) ?: return null
        val d = runCatching { json.parseToJsonElement(detail).jsonObject.mapValues { (it.value as JsonPrimitive).content } }.getOrDefault(emptyMap())
        return JournalRecord(id, device_id, t, occurred_ms, d, modified_ms, deleted_ms)
    }

    private fun JournalRecord.toRow() =
        Journal_event(
            id,
            deviceId,
            type.api,
            occurredMs,
            JsonObject(detail.mapValues { JsonPrimitive(it.value) }).toString(),
            modifiedMs,
            deletedMs,
        )

    private fun Session_note.toRecord() = SessionNoteRecord(id, device_id, started_ms, ended_ms, note, modified_ms, deleted_ms)

    private fun SessionNoteRecord.toRow() = Session_note(id, deviceId, startedMs, endedMs, note, modifiedMs, deletedMs)

    private fun Measurement_minute.toRecord() =
        MinuteRecord(
            device_id,
            minute_ms,
            rssi_avg,
            rssi_min.toInt(),
            rssi_max.toInt(),
            samples.toInt(),
            uploaded == 1L,
        )

    private fun Sighting.toRecord() = SightingRecord(device_id, sentinel_id, seen_ms, rssi_smoothed, proximity?.toInt())

    private fun Line_probe.toRecord() =
        LineProbeRecord(
            id,
            app_device_id,
            probed_ms,
            median_ms,
            loss_pct,
            jitter_ms,
            network_type,
            rssi?.toInt(),
            control_reachable?.let { it == 1L },
            uploaded == 1L,
            channel?.toInt(),
        )

    private fun Line_episode.toRecord() = LineEpisodeRecord(id, app_device_id, kind, cause, started_ms, ended_ms, modified_ms)

    // --- appareils suivis ---------------------------------------------------------------------
    override fun observeTrackedDevices(): Flow<List<TrackedDeviceRecord>> =
        q
            .selectTracked()
            .asFlow()
            .mapToList(io)
            .map { l -> l.map { it.toRecord() } }

    override suspend fun trackedDevices(includeDeleted: Boolean) =
        io {
            (if (includeDeleted) q.selectTrackedAll().executeAsList() else q.selectTracked().executeAsList()).map { it.toRecord() }
        }

    override suspend fun trackedDevice(id: String) = io { q.selectTrackedById(id).executeAsOneOrNull()?.toRecord() }

    override suspend fun upsertTrackedDevice(record: TrackedDeviceRecord): Unit = io { q.upsertTracked(record.toRow()) }

    override suspend fun updateLastSeen(
        id: String,
        lastSeenMs: Long,
        rssi: Int,
    ): Unit = io { q.updateLastSeen(lastSeenMs, rssi.toLong(), id) }

    override fun observeAppDevices() =
        q
            .selectAppDevices()
            .asFlow()
            .mapToList(io)
            .map { l -> l.map { it.toRecord() } }

    override suspend fun appDevices() = io { q.selectAppDevices().executeAsList().map { it.toRecord() } }

    override suspend fun upsertAppDevice(record: AppDeviceRecord): Unit = io { q.upsertAppDevice(record.toRow()) }

    override fun observeAlertRules() =
        q
            .selectRules()
            .asFlow()
            .mapToList(io)
            .map { l -> l.map { it.toRecord() } }

    override suspend fun alertRules() = io { q.selectRules().executeAsList().map { it.toRecord() } }

    override suspend fun upsertAlertRule(record: AlertRuleRecord): Unit = io { q.upsertRule(record.toRow()) }

    override fun observeJournal(limit: Int) =
        q
            .selectJournal(limit.toLong())
            .asFlow()
            .mapToList(io)
            .map { l -> l.mapNotNull { it.toRecord() } }

    override suspend fun journal() = io { q.selectJournal(100_000).executeAsList().mapNotNull { it.toRecord() } }

    override suspend fun journalById(id: String) = io { q.selectJournalById(id).executeAsOneOrNull()?.toRecord() }

    override suspend fun upsertJournal(record: JournalRecord): Unit = io { q.upsertJournal(record.toRow()) }

    override fun observeSessionNotes(deviceId: String) =
        q
            .selectNotesForDevice(deviceId)
            .asFlow()
            .mapToList(io)
            .map { l -> l.map { it.toRecord() } }

    override suspend fun sessionNotes() = io { q.selectNotes().executeAsList().map { it.toRecord() } }

    override suspend fun upsertSessionNote(record: SessionNoteRecord): Unit = io { q.upsertNote(record.toRow()) }

    // --- mesures ------------------------------------------------------------------------------
    override suspend fun insertMeasurements(items: List<Measurement>) =
        io {
            q.transaction {
                items.forEach {
                    q.insertMeasurement(
                        dev.assami.signaltrack.db.Measurement(
                            it.deviceId,
                            it.timestampMs,
                            it.rssiRaw.toLong(),
                            it.rssiSmoothed,
                        ),
                    )
                }
            }
        }

    override suspend fun measurements(
        deviceId: String,
        fromMs: Long,
        toMs: Long,
    ) = io {
        q.selectMeasurements(deviceId, fromMs, toMs).executeAsList().map { Measurement(it.device_id, it.timestamp_ms, it.rssi_raw.toInt(), it.rssi_smoothed) }
    }

    override fun observeMeasurements(
        deviceId: String,
        fromMs: Long,
    ) = q
        .selectMeasurements(deviceId, fromMs, Long.MAX_VALUE)
        .asFlow()
        .mapToList(io)
        .map { l -> l.map { Measurement(it.device_id, it.timestamp_ms, it.rssi_raw.toInt(), it.rssi_smoothed) } }

    override suspend fun upsertMinutes(items: List<MinuteRecord>) =
        io {
            q.transaction {
                items.forEach {
                    q.upsertMinute(
                        Measurement_minute(
                            it.deviceId,
                            it.minuteStartMs,
                            it.rssiAvg,
                            it.rssiMin.toLong(),
                            it.rssiMax.toLong(),
                            it.samples.toLong(),
                            if (it.uploaded) 1 else 0,
                        ),
                    )
                }
            }
        }

    override suspend fun minutes(
        deviceId: String,
        fromMs: Long,
        toMs: Long,
    ) = io {
        q
            .selectMinutes(
                deviceId,
                fromMs,
                toMs,
            ).executeAsList()
            .map { it.toRecord() }
    }

    override suspend fun pendingMinutes(limit: Int) = io { q.selectPendingMinutes(limit.toLong()).executeAsList().map { it.toRecord() } }

    override suspend fun markMinutesUploaded(items: List<MinuteRecord>) =
        io {
            q.transaction {
                items.forEach {
                    q.markMinuteUploaded(
                        it.deviceId,
                        it.minuteStartMs,
                    )
                }
            }
        }

    override suspend fun purgeBefore(cutoffMs: Long): Int =
        io {
            q.transactionWithResult {
                q.purgeMeasurements(cutoffMs)
                val a = q.changes().executeAsOne()
                q.purgeMinutes(cutoffMs)
                val b = q.changes().executeAsOne()
                q.purgeProbes(cutoffMs)
                val c = q.changes().executeAsOne()
                q.purgeJournal(cutoffMs)
                val d = q.changes().executeAsOne()
                (a + b + c + d).toInt()
            }
        }

    override suspend fun upsertSighting(record: SightingRecord): Unit =
        io {
            q.upsertSighting(Sighting(record.deviceId, record.sentinelId, record.seenMs, record.rssiSmoothed, record.proximity?.toLong()))
        }

    override suspend fun sightings(deviceId: String) = io { q.selectSightingsForDevice(deviceId).executeAsList().map { it.toRecord() } }

    override fun observeSightings() =
        q
            .selectSightings()
            .asFlow()
            .mapToList(io)
            .map { l -> l.map { it.toRecord() } }

    // --- ligne --------------------------------------------------------------------------------
    override suspend fun insertProbe(record: LineProbeRecord): Unit =
        io {
            q.insertProbe(
                Line_probe(
                    record.id,
                    record.appDeviceId,
                    record.probedMs,
                    record.medianMs,
                    record.lossPct,
                    record.jitterMs,
                    record.networkType,
                    record.rssi?.toLong(),
                    record.controlReachable.toLong(),
                    if (record.uploaded) 1 else 0,
                    record.channel?.toLong(),
                ),
            )
        }

    override suspend fun probes(
        fromMs: Long,
        toMs: Long,
    ) = io { q.selectProbes(fromMs, toMs).executeAsList().map { it.toRecord() } }

    override fun observeProbes(fromMs: Long) =
        q
            .selectProbes(fromMs, Long.MAX_VALUE)
            .asFlow()
            .mapToList(io)
            .map { l -> l.map { it.toRecord() } }

    override suspend fun pendingProbes(limit: Int) = io { q.selectPendingProbes(limit.toLong()).executeAsList().map { it.toRecord() } }

    override suspend fun markProbesUploaded(ids: List<String>) = io { ids.chunked(500).forEach { q.markProbeUploaded(it) } }

    override suspend fun upsertLineEpisode(record: LineEpisodeRecord): Unit =
        io {
            q.upsertEpisode(Line_episode(record.id, record.appDeviceId, record.kind, record.cause, record.startedMs, record.endedMs, record.modifiedMs))
        }

    override suspend fun lineEpisodes() = io { q.selectEpisodes().executeAsList().map { it.toRecord() } }

    // --- appareils inconnus ---------------------------------------------------------------------
    override suspend fun observations() =
        io {
            q.selectObservations().executeAsList().map {
                Observation(
                    it.fingerprint,
                    it.first_seen_ms,
                    it.last_seen_ms,
                    it.context_changes.toInt(),
                    ObservationStatus.valueOf(it.status),
                    it.alerted_at_ms,
                    it.last_context_id,
                )
            }
        }

    override suspend fun saveObservations(items: List<Observation>) =
        io {
            q.transaction {
                q.deleteObservations()
                items.forEach {
                    q.insertObservation(
                        dev.assami.signaltrack.db.Observation(
                            it.fingerprint,
                            it.firstSeenMs,
                            it.lastSeenMs,
                            it.contextChanges.toLong(),
                            it.status.name,
                            it.alertedAtMs,
                            it.lastContextId,
                        ),
                    )
                }
            }
        }

    // --- réglages, curseurs, méta -----------------------------------------------------------------
    override fun observeSettings(): Flow<UserSettings> =
        q
            .selectKv(KEY_SETTINGS)
            .asFlow()
            .mapToList(io)
            .map { l -> l.firstOrNull()?.let(::decodeSettings) ?: UserSettings() }

    override suspend fun settings() = io { q.selectKv(KEY_SETTINGS).executeAsOneOrNull()?.let(::decodeSettings) ?: UserSettings() }

    override suspend fun saveSettings(settings: UserSettings): Unit = io { q.upsertKv(KEY_SETTINGS, Codecs.encodeSettings(settings).toString()) }

    private fun decodeSettings(raw: String) = runCatching { Codecs.decodeSettings(json.parseToJsonElement(raw).jsonObject) }.getOrDefault(UserSettings())

    override suspend fun syncCursor(table: String) = io { q.selectCursor(table).executeAsOneOrNull()?.let { it.after_ts to it.after_id } ?: (null to null) }

    override suspend fun saveSyncCursor(
        table: String,
        afterTs: String?,
        afterId: String?,
    ): Unit = io { q.upsertCursor(table, afterTs, afterId) }

    override suspend fun meta(key: String) = io { q.selectKv("meta:$key").executeAsOneOrNull() }

    override suspend fun putMeta(
        key: String,
        value: String?,
    ): Unit = io { if (value == null) q.deleteKv("meta:$key") else q.upsertKv("meta:$key", value) }

    override suspend fun enqueue(
        table: String,
        rowId: String,
        op: OutboxOp,
        payload: String,
        createdMs: Long,
    ): Unit =
        io {
            q.insertOutbox(table, rowId, op.name, payload, createdMs)
        }

    override suspend fun outbox(limit: Int) =
        io {
            q.selectOutbox(limit.toLong()).executeAsList().map {
                OutboxEntry(
                    it.id,
                    it.table_name,
                    it.row_id,
                    OutboxOp.valueOf(it.op),
                    it.payload,
                    it.created_ms,
                    it.attempts.toInt(),
                )
            }
        }

    override suspend fun removeOutbox(ids: List<Long>) = io { ids.chunked(500).forEach { q.deleteOutbox(it) } }

    override suspend fun bumpOutboxAttempts(ids: List<Long>) = io { ids.chunked(500).forEach { q.bumpOutbox(it) } }

    override suspend fun wipe(): Unit = io { q.wipeAll() }

    companion object {
        const val KEY_SETTINGS = "settings"
    }
}
