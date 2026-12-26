package dev.assami.signaltrack.shared.sync

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.sync.Backoff
import dev.assami.signaltrack.core.sync.ConflictResolver
import dev.assami.signaltrack.core.sync.Outbox
import dev.assami.signaltrack.core.sync.OutboxEntry
import dev.assami.signaltrack.core.sync.OutboxOp
import dev.assami.signaltrack.core.sync.needsFullResync
import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.remote.BackendException
import dev.assami.signaltrack.shared.remote.RemoteSync
import dev.assami.signaltrack.shared.store.LocalStore
import dev.assami.signaltrack.shared.sync.Codecs.str
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

sealed class SyncStatus {
    data object Idle : SyncStatus()

    data object Running : SyncStatus()

    data class Done(
        val atMs: Long,
        val pushed: Int,
        val pulled: Int,
    ) : SyncStatus()

    data class Failed(
        val atMs: Long,
        val message: String,
        val nextRetryMs: Long,
    ) : SyncStatus()

    data object SignedOut : SyncStatus()
}

data class SyncReport(
    val pushed: Int,
    val pulled: Int,
    val uploadedMinutes: Int,
    val uploadedProbes: Int,
)

/**
 * Synchronisation (annexe A.2) :
 * 1. envoi de la file compactée par lots de 100, dans l'ordre parents → enfants ;
 * 2. envoi des agrégats minute et des sondes (upsert, ajout seul) ;
 * 3. reprise par pages avec curseur (updated_at, id), fusion « la dernière modification gagne ».
 */
class SyncEngine(
    private val store: LocalStore,
    private val remote: RemoteSync,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()
    private var failures = 0
    private var forbidden: BackendException? = null
    private val json = Json { ignoreUnknownKeys = true }

    /** Délai conseillé avant le prochain essai après une erreur. */
    fun nextRetryDelayMs(): Long = Backoff.delayMs(failures)

    @Suppress("TooGenericExceptionCaught")
    suspend fun syncOnce(): SyncReport =
        mutex.withLock {
            _status.value = SyncStatus.Running
            forbidden = null
            try {
                val now = clock.nowMs()
                val last = store.meta(META_LAST_SYNC)?.toLongOrNull()
                if (needsFullResync(last, now)) {
                    for (t in Codecs.PULL_ORDER) store.saveSyncCursor(t, null, null)
                }
                val pushed = pushOutbox()
                val minutes = pushMinutes()
                val probes = pushProbes()
                var pulled = 0
                for (t in Codecs.PULL_ORDER) pulled += pullTable(t)
                store.putMeta(META_LAST_SYNC, now.toString())
                // Tout le reste est synchronisé ; le refus de droits reste visible.
                forbidden?.let { throw it }
                failures = 0
                _status.value = SyncStatus.Done(clock.nowMs(), pushed, pulled)
                SyncReport(pushed, pulled, minutes, probes)
            } catch (e: BackendException) {
                fail(e.message ?: e.code)
                throw e
            } catch (e: Exception) {
                fail(e.message ?: L10n.t(SharedStrings.networkError))
                throw e
            }
        }

    private fun fail(message: String) {
        failures++
        _status.value = SyncStatus.Failed(clock.nowMs(), message, clock.nowMs() + Backoff.delayMs(failures))
    }

    @Suppress("NestedBlockDepth")
    internal suspend fun pushOutbox(): Int {
        var total = 0
        val entries = Outbox.compact(store.outbox(5_000))
        val byTable = entries.groupBy { it.table }
        for (table in Codecs.PUSH_ORDER) {
            val list = byTable[table] ?: continue
            for (batch in list.chunked(100)) {
                try {
                    val kept = sendRowByRow(batch) { part -> total += remote.push(table, outboxRows(part)) }.map { it.rowId }.toSet()
                    // Toutes les entrées de cette ligne, y compris les états intermédiaires compactés.
                    val ids =
                        store
                            .outbox(5_000)
                            .filter { o ->
                                o.table == table && batch.any { it.rowId == o.rowId && it.rowId !in kept && o.id <= it.id }
                            }.map { it.id }
                    store.removeOutbox(ids)
                } catch (e: BackendException) {
                    store.bumpOutboxAttempts(batch.map { it.id })
                    throw e
                }
            }
        }
        return total
    }

    private fun outboxRows(part: List<OutboxEntry>): JsonArray =
        JsonArray(
            part.map { e ->
                val obj = json.parseToJsonElement(e.payload).jsonObject
                if (e.op == OutboxOp.DELETE && obj["deleted_at"] == null) {
                    JsonObject(
                        obj + (
                            "deleted_at" to
                                Codecs.primitive(
                                    dev.assami.signaltrack.shared.util.IsoTime
                                        .format(e.createdMs),
                                )
                        ),
                    )
                } else {
                    obj
                }
            },
        )

    /**
     * Renvoie les lignes à garder. Un lot refusé est renvoyé ligne par ligne : données invalides (400,
     * 409, 422) écartées, droits refusés (403) gardés pour plus tard sans bloquer le reste. Toute autre
     * erreur (réseau, session, serveur) remonte et rien n'est perdu.
     */
    private suspend fun <T> sendRowByRow(
        items: List<T>,
        send: suspend (List<T>) -> Unit,
    ): List<T> =
        try {
            send(items)
            emptyList()
        } catch (e: BackendException) {
            if (e.status != FORBIDDEN && e.status !in REJECTED) throw e
            when {
                items.size > 1 -> {
                    items.flatMap { sendRowByRow(listOf(it), send) }
                }

                e.status == FORBIDDEN -> {
                    forbidden = e
                    items
                }

                else -> {
                    emptyList()
                }
            }
        }

    @Suppress("LoopWithTooManyJumpStatements")
    internal suspend fun pushMinutes(): Int {
        var n = 0
        while (true) {
            val pending = store.pendingMinutes(500)
            if (pending.isEmpty()) break
            val known =
                store
                    .trackedDevices(includeDeleted = true)
                    .filter { it.deletedMs == null }
                    .map { it.id }
                    .toSet()
            val sendable = pending.filter { it.deviceId in known }
            val kept =
                if (sendable.isEmpty()) {
                    emptyList()
                } else {
                    sendRowByRow(sendable) {
                        remote.upsert(Codecs.MEASUREMENT_MINUTE, JsonArray(it.map(Codecs::encodeMinute)), "tracked_device_id,minute")
                    }
                }
            store.markMinutesUploaded(pending - kept.toSet())
            n += sendable.size - kept.size
            // Des lignes gardées reviendraient indéfiniment : on reprendra à la prochaine synchronisation.
            if (pending.size < 500 || kept.isNotEmpty()) break
        }
        return n
    }

    internal suspend fun pushProbes(): Int {
        val pending = store.pendingProbes(500)
        if (pending.isEmpty()) return 0
        val kept = sendRowByRow(pending) { remote.upsert(Codecs.LINE_PROBE, JsonArray(it.map(Codecs::encodeProbe)), "id") }
        store.markProbesUploaded((pending - kept.toSet()).map { it.id })
        return pending.size - kept.size
    }

    @Suppress("LoopWithTooManyJumpStatements")
    internal suspend fun pullTable(table: String): Int {
        var count = 0
        // Ce qui est déjà reçu ne recompte pas, même relu.
        val (startTs, startId) = store.syncCursor(table)
        // shortcut: 10 s de recul couvrent une écriture du serveur encore ouverte à la lecture précédente,
        // à augmenter si des transactions durent plus longtemps.
        var (afterTs, afterId) = rewind(startTs)?.let { it to null } ?: (startTs to startId)
        while (true) {
            val page = remote.pull(table, afterTs, afterId, PAGE)
            if (page.isEmpty()) break
            val pendingIds =
                store
                    .outbox(5_000)
                    .filter { it.table == table }
                    .map { it.rowId }
                    .toSet()
            for (row in page) {
                apply(table, row, pendingIds)
                if (isNew(row, startTs, startId)) count++
            }
            val last = page.last()
            store.saveSyncCursor(table, last.str("updated_at"), last.str("_cursor_id"))
            afterTs = last.str("updated_at")
            afterId = last.str("_cursor_id")
            if (page.size < PAGE) break
        }
        return count
    }

    private fun rewind(cursorTs: String?): String? =
        cursorTs
            ?.let {
                dev.assami.signaltrack.shared.util.IsoTime
                    .parse(it)
            }?.let {
                dev.assami.signaltrack.shared.util.IsoTime
                    .format(it - PULL_OVERLAP_MS)
            }

    private fun isNew(
        row: JsonObject,
        startTs: String?,
        startId: String?,
    ): Boolean {
        val ts = row.str("updated_at")
        if (startTs == null || ts == null) return true
        return ts > startTs || (ts == startTs && row.str("_cursor_id").orEmpty() > startId.orEmpty())
    }

    /**
     * Sans modification locale en attente, la version du serveur fait foi : il a déjà tranché
     * les conflits (et borné les horloges en avance). Avec une modification en attente, la plus
     * récente gagne, l'horodatage local étant borné par l'heure du serveur.
     */
    private fun remoteWins(
        localModified: Long?,
        remoteModified: Long,
        pending: Boolean,
        serverTs: Long?,
    ): Boolean {
        if (localModified == null || !pending) return true
        val local = serverTs?.let { ConflictResolver.clamp(localModified, it) } ?: localModified
        return remoteModified >= local
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun apply(
        table: String,
        row: JsonObject,
        pendingIds: Set<String>,
    ) {
        val serverTs =
            row.str("updated_at")?.let {
                dev.assami.signaltrack.shared.util.IsoTime
                    .parse(it)
            }

        fun pending(id: String) = id in pendingIds
        when (table) {
            Codecs.USER_SETTING -> {
                val r = Codecs.decodeSettings(row)
                val local = store.settings()
                if (remoteWins(local.modifiedMs.takeIf { it > 0 }, r.modifiedMs, pending("me"), serverTs)) {
                    // Le sel d'empreinte n'est jamais effacé par une version qui n'en a pas.
                    store.saveSettings(r.copy(fingerprintSalt = r.fingerprintSalt ?: local.fingerprintSalt))
                }
            }

            Codecs.APP_DEVICE -> {
                val r = Codecs.decodeAppDevice(row)
                val local = store.appDevices().firstOrNull { it.id == r.id }
                val merged =
                    if (local == null || remoteWins(local.modifiedMs, r.modifiedMs, pending(r.id), serverTs)) {
                        r
                    } else {
                        // Les champs tenus par le serveur (battement, batterie) sont toujours repris.
                        local.copy(lastHeartbeatMs = r.lastHeartbeatMs, batteryPercent = r.batteryPercent, charging = r.charging)
                    }
                store.upsertAppDevice(merged)
            }

            Codecs.TRACKED_DEVICE -> {
                val local = store.trackedDevice(row.str("id") ?: return)
                val r = Codecs.decodeTracked(row, local)
                if (remoteWins(local?.modifiedMs, r.modifiedMs, pending(r.id), serverTs)) store.upsertTrackedDevice(r)
            }

            Codecs.ALERT_RULE -> {
                val r = Codecs.decodeRule(row)
                val local = store.alertRules().firstOrNull { it.id == r.id }
                if (remoteWins(local?.modifiedMs, r.modifiedMs, pending(r.id), serverTs)) store.upsertAlertRule(r)
            }

            Codecs.JOURNAL_EVENT -> {
                val r = Codecs.decodeJournal(row) ?: return
                val local = store.journalById(r.id)
                if (remoteWins(local?.modifiedMs, r.modifiedMs, pending(r.id), serverTs)) store.upsertJournal(r)
            }

            Codecs.SESSION_NOTE -> {
                val r = Codecs.decodeNote(row)
                val local = store.sessionNotes().firstOrNull { it.id == r.id }
                if (remoteWins(local?.modifiedMs, r.modifiedMs, pending(r.id), serverTs)) store.upsertSessionNote(r)
            }

            Codecs.LINE_EPISODE -> {
                val r = Codecs.decodeEpisode(row)
                val local = store.lineEpisodes().firstOrNull { it.id == r.id }
                if (remoteWins(local?.modifiedMs, r.modifiedMs, pending(r.id), serverTs)) store.upsertLineEpisode(r)
            }

            Codecs.DEVICE_SIGHTING -> {
                store.upsertSighting(Codecs.decodeSighting(row))
            }
        }
    }

    companion object {
        private const val FORBIDDEN = 403
        private val REJECTED = setOf(400, 409, 422)
        const val PAGE = 500
        const val PULL_OVERLAP_MS = 10_000L
        const val META_LAST_SYNC = "last_sync_ms"
    }
}
