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

/**
 * Base locale chiffrée (SQLDelight + SQLCipher en production, mémoire pour les tests et la démo).
 * Les écritures « utilisateur » passent par les dépôts, qui alimentent aussi la file d'envoi.
 */
interface LocalStore {
    // Appareils suivis
    fun observeTrackedDevices(): Flow<List<TrackedDeviceRecord>>

    suspend fun trackedDevices(includeDeleted: Boolean = false): List<TrackedDeviceRecord>

    suspend fun trackedDevice(id: String): TrackedDeviceRecord?

    suspend fun upsertTrackedDevice(record: TrackedDeviceRecord)

    suspend fun updateLastSeen(
        id: String,
        lastSeenMs: Long,
        rssi: Int,
    )

    // Téléphones du compte
    fun observeAppDevices(): Flow<List<AppDeviceRecord>>

    suspend fun appDevices(): List<AppDeviceRecord>

    suspend fun upsertAppDevice(record: AppDeviceRecord)

    // Règles d'alerte
    fun observeAlertRules(): Flow<List<AlertRuleRecord>>

    suspend fun alertRules(): List<AlertRuleRecord>

    suspend fun upsertAlertRule(record: AlertRuleRecord)

    // Journal et notes
    fun observeJournal(limit: Int = 500): Flow<List<JournalRecord>>

    suspend fun journal(): List<JournalRecord>

    /** Y compris une ligne supprimée. */
    suspend fun journalById(id: String): JournalRecord?

    suspend fun upsertJournal(record: JournalRecord)

    fun observeSessionNotes(deviceId: String): Flow<List<SessionNoteRecord>>

    suspend fun sessionNotes(): List<SessionNoteRecord>

    suspend fun upsertSessionNote(record: SessionNoteRecord)

    // Mesures (locales uniquement) et agrégats minute (synchronisés)
    suspend fun insertMeasurements(items: List<Measurement>)

    suspend fun measurements(
        deviceId: String,
        fromMs: Long,
        toMs: Long,
    ): List<Measurement>

    fun observeMeasurements(
        deviceId: String,
        fromMs: Long,
    ): Flow<List<Measurement>>

    suspend fun upsertMinutes(items: List<MinuteRecord>)

    suspend fun minutes(
        deviceId: String,
        fromMs: Long,
        toMs: Long,
    ): List<MinuteRecord>

    suspend fun pendingMinutes(limit: Int): List<MinuteRecord>

    suspend fun markMinutesUploaded(items: List<MinuteRecord>)

    suspend fun purgeBefore(cutoffMs: Long): Int

    // Sentinelles
    suspend fun upsertSighting(record: SightingRecord)

    suspend fun sightings(deviceId: String): List<SightingRecord>

    fun observeSightings(): Flow<List<SightingRecord>>

    // Surveillance de ligne
    suspend fun insertProbe(record: LineProbeRecord)

    suspend fun probes(
        fromMs: Long,
        toMs: Long,
    ): List<LineProbeRecord>

    fun observeProbes(fromMs: Long): Flow<List<LineProbeRecord>>

    suspend fun pendingProbes(limit: Int): List<LineProbeRecord>

    suspend fun markProbesUploaded(ids: List<String>)

    suspend fun upsertLineEpisode(record: LineEpisodeRecord)

    suspend fun lineEpisodes(): List<LineEpisodeRecord>

    // Détection d'appareil inconnu (jamais synchronisée)
    suspend fun observations(): List<Observation>

    suspend fun saveObservations(items: List<Observation>)

    // Réglages et état de synchronisation
    fun observeSettings(): Flow<UserSettings>

    suspend fun settings(): UserSettings

    suspend fun saveSettings(settings: UserSettings)

    suspend fun syncCursor(table: String): Pair<String?, String?>

    suspend fun saveSyncCursor(
        table: String,
        afterTs: String?,
        afterId: String?,
    )

    suspend fun meta(key: String): String?

    suspend fun putMeta(
        key: String,
        value: String?,
    )

    // File d'envoi
    suspend fun enqueue(
        table: String,
        rowId: String,
        op: OutboxOp,
        payload: String,
        createdMs: Long,
    )

    suspend fun outbox(limit: Int = 500): List<OutboxEntry>

    suspend fun removeOutbox(ids: List<Long>)

    suspend fun bumpOutboxAttempts(ids: List<Long>)

    /** Effacement complet (déconnexion avec effacement, suppression de compte). */
    suspend fun wipe()
}
