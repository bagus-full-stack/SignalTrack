package dev.assami.signaltrack.shared.store

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.alerts.AlertRule
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.sync.OutboxOp
import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.shared.model.AlertRuleRecord
import dev.assami.signaltrack.shared.model.AlertType
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.model.LineEpisodeRecord
import dev.assami.signaltrack.shared.model.SessionNoteRecord
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.IdGenerator
import dev.assami.signaltrack.shared.sync.Codecs

/**
 * Point unique des modifications faites par l'utilisateur : écriture locale immédiate
 * (l'application fonctionne hors ligne) puis mise en file d'envoi si un compte est connecté.
 */
class Repository(
    val store: LocalStore,
    private val clock: Clock,
    private val ids: IdGenerator,
    /** Faux tant qu'aucun compte n'est connecté : rien n'est mis en file. */
    var syncEnabled: () -> Boolean = { false },
) {
    private suspend fun enqueue(
        table: String,
        rowId: String,
        payload: String,
        delete: Boolean = false,
    ) {
        if (syncEnabled()) store.enqueue(table, rowId, if (delete) OutboxOp.DELETE else OutboxOp.UPSERT, payload, clock.nowMs())
    }

    // --- appareils suivis --------------------------------------------------------------------
    suspend fun track(
        platformId: String,
        detectedName: String?,
        displayName: String?,
        fingerprintHash: String?,
    ): TrackedDeviceRecord {
        val now = clock.nowMs()
        store
            .trackedDevices()
            .firstOrNull { it.platformId == platformId || (fingerprintHash != null && it.fingerprintHash == fingerprintHash) }
            ?.let { existing ->
                val updated = existing.copy(platformId = platformId, detectedName = detectedName ?: existing.detectedName)
                store.upsertTrackedDevice(updated)
                return updated
            }
        val record =
            TrackedDeviceRecord(
                id = ids.uuid(),
                platformId = platformId,
                displayName = (displayName?.takeIf { it.isNotBlank() } ?: detectedName ?: L10n.t(SharedStrings.unnamedDevice)).trim().take(60),
                detectedName = detectedName,
                fingerprintHash = fingerprintHash,
                rssiAtOneMeter = null,
                firstSeenMs = now,
                lastSeenMs = now,
                modifiedMs = now,
            )
        store.upsertTrackedDevice(record)
        enqueue(Codecs.TRACKED_DEVICE, record.id, Codecs.encodeTracked(record).toString())
        return record
    }

    suspend fun rename(
        id: String,
        name: String,
    ) = updateTracked(id) { it.copy(displayName = name.trim().take(60).ifEmpty { it.displayName }) }

    suspend fun calibrate(
        id: String,
        rssiAtOneMeter: Int,
    ) = updateTracked(id) { it.copy(rssiAtOneMeter = rssiAtOneMeter.coerceIn(-100, -20)) }

    suspend fun untrack(id: String) {
        updateTracked(id, delete = true) { it.copy(deletedMs = clock.nowMs()) }
        for (rule in store.alertRules().filter { it.deviceId == id }) deleteRule(rule.id)
    }

    private suspend fun updateTracked(
        id: String,
        delete: Boolean = false,
        change: (TrackedDeviceRecord) -> TrackedDeviceRecord,
    ) {
        val current = store.trackedDevice(id) ?: return
        val updated = change(current).copy(modifiedMs = clock.nowMs())
        store.upsertTrackedDevice(updated)
        enqueue(Codecs.TRACKED_DEVICE, id, Codecs.encodeTracked(updated).toString(), delete)
    }

    // --- règles d'alerte ---------------------------------------------------------------------
    suspend fun setThresholdRule(
        deviceId: String,
        thresholdDbm: Int,
        enabled: Boolean = true,
    ): AlertRuleRecord = saveRule(deviceId, AlertType.THRESHOLD, enabled) { it.copy(thresholdDbm = thresholdDbm.coerceIn(-110, -20), lossDelaySeconds = null) }

    suspend fun setLossRule(
        deviceId: String,
        delaySeconds: Int,
        enabled: Boolean = true,
    ): AlertRuleRecord = saveRule(deviceId, AlertType.LOSS, enabled) { it.copy(lossDelaySeconds = delaySeconds.coerceIn(10, 600), thresholdDbm = null) }

    private suspend fun saveRule(
        deviceId: String,
        type: AlertType,
        enabled: Boolean,
        fill: (AlertRuleRecord) -> AlertRuleRecord,
    ): AlertRuleRecord {
        val now = clock.nowMs()
        val existing = store.alertRules().firstOrNull { it.deviceId == deviceId && it.type == type }
        val base = existing ?: AlertRuleRecord(ids.uuid(), deviceId, type, null, null, enabled, now)
        val record = fill(base).copy(enabled = enabled, modifiedMs = now, deletedMs = null)
        store.upsertAlertRule(record)
        enqueue(Codecs.ALERT_RULE, record.id, Codecs.encodeRule(record).toString())
        return record
    }

    suspend fun deleteRule(id: String) {
        val rule = store.alertRules().firstOrNull { it.id == id } ?: return
        val now = clock.nowMs()
        val deleted = rule.copy(modifiedMs = now, deletedMs = now)
        store.upsertAlertRule(deleted)
        enqueue(Codecs.ALERT_RULE, id, Codecs.encodeRule(deleted).toString(), delete = true)
    }

    suspend fun rulesFor(deviceId: String): List<AlertRule> = store.alertRules().filter { it.deviceId == deviceId }.mapNotNull { it.toCore() }

    // --- journal et notes ---------------------------------------------------------------------
    suspend fun log(
        type: JournalType,
        deviceId: String?,
        occurredMs: Long,
        detail: Map<String, String> = emptyMap(),
    ): JournalRecord {
        val record = JournalRecord(ids.uuid(), deviceId, type, occurredMs, detail.limitSize(), clock.nowMs())
        store.upsertJournal(record)
        enqueue(Codecs.JOURNAL_EVENT, record.id, Codecs.encodeJournal(record).toString())
        return record
    }

    suspend fun addNote(
        deviceId: String,
        startedMs: Long,
        endedMs: Long?,
        note: String,
    ): SessionNoteRecord? {
        val text = note.trim().take(500)
        if (text.isEmpty()) return null
        val record = SessionNoteRecord(ids.uuid(), deviceId, startedMs, endedMs?.coerceAtLeast(startedMs), text, clock.nowMs())
        store.upsertSessionNote(record)
        enqueue(Codecs.SESSION_NOTE, record.id, Codecs.encodeNote(record).toString())
        return record
    }

    suspend fun editNote(
        record: SessionNoteRecord,
        note: String,
    ) {
        val text = note.trim().take(500)
        if (text.isEmpty()) return
        val updated = record.copy(note = text, modifiedMs = clock.nowMs())
        store.upsertSessionNote(updated)
        enqueue(Codecs.SESSION_NOTE, record.id, Codecs.encodeNote(updated).toString())
    }

    suspend fun deleteNote(record: SessionNoteRecord) {
        val now = clock.nowMs()
        val deleted = record.copy(modifiedMs = now, deletedMs = now)
        store.upsertSessionNote(deleted)
        enqueue(Codecs.SESSION_NOTE, record.id, Codecs.encodeNote(deleted).toString(), delete = true)
    }

    suspend fun saveLineEpisode(record: LineEpisodeRecord) {
        val r = record.copy(modifiedMs = clock.nowMs())
        store.upsertLineEpisode(r)
        enqueue(Codecs.LINE_EPISODE, r.id, Codecs.encodeEpisode(r).toString())
    }

    // --- réglages et téléphone courant ------------------------------------------------------------
    suspend fun updateSettings(change: (UserSettings) -> UserSettings): UserSettings {
        val updated = change(store.settings()).copy(modifiedMs = clock.nowMs())
        store.saveSettings(updated)
        enqueue(Codecs.USER_SETTING, "me", Codecs.encodeSettings(updated).toString())
        return updated
    }

    /** Identifiant stable de ce téléphone (créé au premier lancement). */
    suspend fun thisDevice(
        platform: Platform,
        defaultName: String,
        appVersion: String,
    ): AppDeviceRecord {
        val id = store.meta(META_DEVICE_ID)
        val existing = id?.let { i -> store.appDevices().firstOrNull { it.id == i } }
        if (existing != null) {
            if (existing.appVersion != appVersion) return saveAppDevice(existing.copy(appVersion = appVersion))
            return existing
        }
        val newId = id ?: ids.uuid().also { store.putMeta(META_DEVICE_ID, it) }
        return saveAppDevice(
            AppDeviceRecord(
                newId,
                platform,
                DeviceRole.RECEIVER,
                defaultName.take(60),
                null,
                appVersion = appVersion,
                modifiedMs = clock.nowMs(),
            ),
        )
    }

    suspend fun setRole(
        device: AppDeviceRecord,
        role: DeviceRole,
        room: String?,
    ): AppDeviceRecord = saveAppDevice(device.copy(role = role, room = room?.trim()?.take(40)?.ifEmpty { null }))

    suspend fun renameThisDevice(
        device: AppDeviceRecord,
        name: String,
    ) = saveAppDevice(device.copy(name = name.trim().take(60).ifEmpty { device.name }))

    /** F-SEN-01 : retire un téléphone du compte (suppression logique, propagée par la synchronisation). */
    suspend fun removePhone(device: AppDeviceRecord) {
        val now = clock.nowMs()
        val removed = device.copy(deletedMs = now, modifiedMs = now)
        store.upsertAppDevice(removed)
        enqueue(Codecs.APP_DEVICE, device.id, Codecs.encodeAppDevice(removed).toString(), delete = true)
    }

    suspend fun setRoomOffset(
        device: AppDeviceRecord,
        offsetDb: Double,
    ) = saveAppDevice(device.copy(roomOffsetDb = offsetDb.coerceIn(-30.0, 30.0)))

    private suspend fun saveAppDevice(record: AppDeviceRecord): AppDeviceRecord {
        val r = record.copy(modifiedMs = clock.nowMs())
        store.upsertAppDevice(r)
        enqueue(Codecs.APP_DEVICE, r.id, Codecs.encodeAppDevice(r).toString())
        return r
    }

    /** À la connexion d'un compte : tout ce qui existe localement part au serveur. */
    suspend fun enqueueEverything() {
        if (!syncEnabled()) return
        enqueue(Codecs.USER_SETTING, "me", Codecs.encodeSettings(store.settings()).toString())
        store.appDevices().forEach { enqueue(Codecs.APP_DEVICE, it.id, Codecs.encodeAppDevice(it).toString()) }
        store.trackedDevices(includeDeleted = true).forEach { enqueue(Codecs.TRACKED_DEVICE, it.id, Codecs.encodeTracked(it).toString()) }
        store.alertRules().forEach { enqueue(Codecs.ALERT_RULE, it.id, Codecs.encodeRule(it).toString()) }
        store.journal().forEach { enqueue(Codecs.JOURNAL_EVENT, it.id, Codecs.encodeJournal(it).toString()) }
        store.sessionNotes().forEach { enqueue(Codecs.SESSION_NOTE, it.id, Codecs.encodeNote(it).toString()) }
        store.lineEpisodes().forEach { enqueue(Codecs.LINE_EPISODE, it.id, Codecs.encodeEpisode(it).toString()) }
    }

    companion object {
        const val DEFAULT_NAME = "Appareil sans nom"
        const val META_DEVICE_ID = "this_device_id"

        /** La colonne detail est limitée à 2 Ko côté serveur. */
        fun Map<String, String>.limitSize(maxChars: Int = 1500): Map<String, String> {
            var total = 0
            return entries
                .takeWhile {
                    total += it.key.length + it.value.length + 6
                    total <= maxChars
                }.associate { it.key to it.value.take(200) }
        }
    }
}

fun AlertRuleRecord.toCore(): AlertRule? =
    if (deletedMs != null) {
        null
    } else {
        when (type) {
            AlertType.THRESHOLD -> thresholdDbm?.takeIf { it in -110..-20 }?.let { AlertRule.Threshold(id, deviceId, it, enabled) }
            AlertType.LOSS -> lossDelaySeconds?.takeIf { it in 10..600 }?.let { AlertRule.Loss(id, deviceId, it, enabled) }
        }
    }
