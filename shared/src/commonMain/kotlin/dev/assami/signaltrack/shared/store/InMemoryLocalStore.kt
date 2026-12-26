package dev.assami.signaltrack.shared.store

import dev.assami.signaltrack.core.model.Measurement
import dev.assami.signaltrack.core.sync.OutboxEntry
import dev.assami.signaltrack.core.sync.OutboxOp
import dev.assami.signaltrack.core.tracking.Observation
import dev.assami.signaltrack.shared.model.AlertRuleRecord
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.LineEpisodeRecord
import dev.assami.signaltrack.shared.model.LineProbeRecord
import dev.assami.signaltrack.shared.model.MinuteRecord
import dev.assami.signaltrack.shared.model.SessionNoteRecord
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Implémentation en mémoire : tests, mode démo et aperçus d'interface. */
@Suppress("TooManyFunctions")
class InMemoryLocalStore : LocalStore {
    private val tracked = MutableStateFlow<Map<String, TrackedDeviceRecord>>(emptyMap())
    private val appDevs = MutableStateFlow<Map<String, AppDeviceRecord>>(emptyMap())
    private val rules = MutableStateFlow<Map<String, AlertRuleRecord>>(emptyMap())
    private val journalFlow = MutableStateFlow<Map<String, JournalRecord>>(emptyMap())
    private val notes = MutableStateFlow<Map<String, SessionNoteRecord>>(emptyMap())
    private val measurementsFlow = MutableStateFlow<List<Measurement>>(emptyList())
    private val minutesMap = mutableMapOf<Pair<String, Long>, MinuteRecord>()
    private val sightingsFlow = MutableStateFlow<Map<Pair<String, String>, SightingRecord>>(emptyMap())
    private val probesFlow = MutableStateFlow<Map<String, LineProbeRecord>>(emptyMap())
    private val episodes = mutableMapOf<String, LineEpisodeRecord>()
    private var observationList = listOf<Observation>()
    private val settingsFlow = MutableStateFlow(UserSettings())
    private val cursors = mutableMapOf<String, Pair<String?, String?>>()
    private val metaMap = mutableMapOf<String, String>()
    private val outboxList = mutableListOf<OutboxEntry>()
    private var outboxSeq = 0L

    override fun observeTrackedDevices(): Flow<List<TrackedDeviceRecord>> =
        tracked.map { m -> m.values.filter { it.deletedMs == null }.sortedBy { it.displayName.lowercase() } }

    override suspend fun trackedDevices(includeDeleted: Boolean) =
        tracked.value.values
            .filter { includeDeleted || it.deletedMs == null }
            .sortedBy { it.displayName.lowercase() }

    override suspend fun trackedDevice(id: String) = tracked.value[id]

    override suspend fun upsertTrackedDevice(record: TrackedDeviceRecord) {
        tracked.value = tracked.value + (record.id to record)
    }

    override suspend fun updateLastSeen(
        id: String,
        lastSeenMs: Long,
        rssi: Int,
    ) {
        val r = tracked.value[id] ?: return
        tracked.value = tracked.value + (id to r.copy(lastSeenMs = lastSeenMs, lastRssi = rssi))
    }

    override fun observeAppDevices() = appDevs.map { m -> m.values.filter { it.deletedMs == null }.sortedBy { it.name } }

    override suspend fun appDevices() =
        appDevs.value.values
            .filter { it.deletedMs == null }
            .sortedBy { it.name }

    override suspend fun upsertAppDevice(record: AppDeviceRecord) {
        appDevs.value = appDevs.value + (record.id to record)
    }

    override fun observeAlertRules() = rules.map { m -> m.values.filter { it.deletedMs == null } }

    override suspend fun alertRules() = rules.value.values.filter { it.deletedMs == null }

    override suspend fun upsertAlertRule(record: AlertRuleRecord) {
        rules.value = rules.value + (record.id to record)
    }

    override fun observeJournal(limit: Int) =
        journalFlow.map { m ->
            m.values
                .filter { it.deletedMs == null }
                .sortedByDescending { it.occurredMs }
                .take(limit)
        }

    override suspend fun journalById(id: String) = journalFlow.value[id]

    override suspend fun journal() =
        journalFlow.value.values
            .filter { it.deletedMs == null }
            .sortedByDescending { it.occurredMs }

    override suspend fun upsertJournal(record: JournalRecord) {
        journalFlow.value = journalFlow.value + (record.id to record)
    }

    override fun observeSessionNotes(deviceId: String) =
        notes.map { m -> m.values.filter { it.deviceId == deviceId && it.deletedMs == null }.sortedByDescending { it.startedMs } }

    override suspend fun sessionNotes() = notes.value.values.filter { it.deletedMs == null }

    override suspend fun upsertSessionNote(record: SessionNoteRecord) {
        notes.value = notes.value + (record.id to record)
    }

    override suspend fun insertMeasurements(items: List<Measurement>) {
        measurementsFlow.value = measurementsFlow.value + items
    }

    override suspend fun measurements(
        deviceId: String,
        fromMs: Long,
        toMs: Long,
    ) = measurementsFlow.value.filter { it.deviceId == deviceId && it.timestampMs in fromMs..toMs }

    override fun observeMeasurements(
        deviceId: String,
        fromMs: Long,
    ) = measurementsFlow.map { l -> l.filter { it.deviceId == deviceId && it.timestampMs >= fromMs } }

    override suspend fun upsertMinutes(items: List<MinuteRecord>) {
        for (m in items) minutesMap[m.deviceId to m.minuteStartMs] = m
    }

    override suspend fun minutes(
        deviceId: String,
        fromMs: Long,
        toMs: Long,
    ) = minutesMap.values.filter { it.deviceId == deviceId && it.minuteStartMs in fromMs..toMs }.sortedBy { it.minuteStartMs }

    override suspend fun pendingMinutes(limit: Int) =
        minutesMap.values
            .filter { !it.uploaded }
            .sortedBy { it.minuteStartMs }
            .take(limit)

    override suspend fun markMinutesUploaded(items: List<MinuteRecord>) {
        for (m in items) minutesMap[m.deviceId to m.minuteStartMs]?.let { minutesMap[m.deviceId to m.minuteStartMs] = it.copy(uploaded = true) }
    }

    override suspend fun purgeBefore(cutoffMs: Long): Int {
        val before = measurementsFlow.value.size + minutesMap.size + probesFlow.value.size
        measurementsFlow.value = measurementsFlow.value.filter { it.timestampMs >= cutoffMs }
        minutesMap.entries.removeAll { it.value.minuteStartMs < cutoffMs }
        probesFlow.value = probesFlow.value.filterValues { it.probedMs >= cutoffMs }
        val journalBefore = journalFlow.value.size
        journalFlow.value = journalFlow.value.filterValues { it.occurredMs >= cutoffMs }
        return before - (measurementsFlow.value.size + minutesMap.size + probesFlow.value.size) + journalBefore - journalFlow.value.size
    }

    override suspend fun upsertSighting(record: SightingRecord) {
        sightingsFlow.value = sightingsFlow.value + ((record.deviceId to record.sentinelId) to record)
    }

    override suspend fun sightings(deviceId: String) = sightingsFlow.value.values.filter { it.deviceId == deviceId }

    override fun observeSightings() = sightingsFlow.map { it.values.toList() }

    override suspend fun insertProbe(record: LineProbeRecord) {
        probesFlow.value = probesFlow.value + (record.id to record)
    }

    override suspend fun probes(
        fromMs: Long,
        toMs: Long,
    ) = probesFlow.value.values
        .filter { it.probedMs in fromMs..toMs }
        .sortedBy { it.probedMs }

    override fun observeProbes(fromMs: Long) = probesFlow.map { m -> m.values.filter { it.probedMs >= fromMs }.sortedBy { it.probedMs } }

    override suspend fun pendingProbes(limit: Int) =
        probesFlow.value.values
            .filter { !it.uploaded }
            .sortedBy { it.probedMs }
            .take(limit)

    override suspend fun markProbesUploaded(ids: List<String>) {
        probesFlow.value = probesFlow.value.mapValues { (k, v) -> if (k in ids) v.copy(uploaded = true) else v }
    }

    override suspend fun upsertLineEpisode(record: LineEpisodeRecord) {
        episodes[record.id] = record
    }

    override suspend fun lineEpisodes() = episodes.values.sortedByDescending { it.startedMs }

    override suspend fun observations() = observationList

    override suspend fun saveObservations(items: List<Observation>) {
        observationList = items
    }

    override fun observeSettings(): Flow<UserSettings> = settingsFlow

    override suspend fun settings() = settingsFlow.value

    override suspend fun saveSettings(settings: UserSettings) {
        settingsFlow.value = settings
    }

    override suspend fun syncCursor(table: String) = cursors[table] ?: (null to null)

    override suspend fun saveSyncCursor(
        table: String,
        afterTs: String?,
        afterId: String?,
    ) {
        cursors[table] = afterTs to afterId
    }

    override suspend fun meta(key: String) = metaMap[key]

    override suspend fun putMeta(
        key: String,
        value: String?,
    ) {
        if (value == null) metaMap.remove(key) else metaMap[key] = value
    }

    override suspend fun enqueue(
        table: String,
        rowId: String,
        op: OutboxOp,
        payload: String,
        createdMs: Long,
    ) {
        outboxList += OutboxEntry(++outboxSeq, table, rowId, op, payload, createdMs)
    }

    override suspend fun outbox(limit: Int) = outboxList.sortedBy { it.id }.take(limit)

    override suspend fun removeOutbox(ids: List<Long>) {
        outboxList.removeAll { it.id in ids }
    }

    override suspend fun bumpOutboxAttempts(ids: List<Long>) {
        for (i in outboxList.indices) if (outboxList[i].id in ids) outboxList[i] = outboxList[i].copy(attempts = outboxList[i].attempts + 1)
    }

    override suspend fun wipe() {
        tracked.value = emptyMap()
        appDevs.value = emptyMap()
        rules.value = emptyMap()
        journalFlow.value = emptyMap()
        notes.value = emptyMap()
        measurementsFlow.value = emptyList()
        minutesMap.clear()
        sightingsFlow.value = emptyMap()
        probesFlow.value = emptyMap()
        episodes.clear()
        observationList = emptyList()
        settingsFlow.value = UserSettings()
        cursors.clear()
        metaMap.clear()
        outboxList.clear()
    }
}
