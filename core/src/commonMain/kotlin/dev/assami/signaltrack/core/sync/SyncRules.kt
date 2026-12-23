package dev.assami.signaltrack.core.sync

/**
 * Règles de synchronisation (annexes, partie A.2).
 *
 * - modified_at : horodatage de la modification, fourni par le téléphone et borné par le serveur ;
 *   il tranche les conflits (la dernière modification gagne).
 * - updated_at : heure du serveur, utilisée seulement comme curseur de reprise.
 */
interface Syncable {
    val id: String
    val modifiedMs: Long
    val deletedMs: Long?
}

object ConflictResolver {
    /** Avance maximale admise pour une horloge de téléphone. */
    const val MAX_CLOCK_SKEW_MS = 5 * 60_000L

    /** Borne l'horodatage comme le fait le serveur (fonction clamp_modified_at). */
    fun clamp(
        modifiedMs: Long,
        serverNowMs: Long,
    ): Long = if (modifiedMs > serverNowMs + MAX_CLOCK_SKEW_MS) serverNowMs else modifiedMs

    /** Version gagnante entre la version locale et la version distante. */
    fun <T : Syncable> resolve(
        local: T?,
        remote: T?,
    ): T? =
        when {
            local == null -> remote

            remote == null -> local

            remote.modifiedMs > local.modifiedMs -> remote

            remote.modifiedMs < local.modifiedMs -> local

            // Égalité : on départage par l'identifiant pour obtenir le même résultat sur tous les téléphones.
            else -> if (remote.hashKey() >= local.hashKey()) remote else local
        }

    private fun Syncable.hashKey(): String = "$id|${deletedMs ?: 0}|$modifiedMs"

    /** Fusionne une page de lignes distantes dans l'état local. */
    fun <T : Syncable> merge(
        local: Map<String, T>,
        remote: List<T>,
    ): MergeResult<T> {
        val toWrite = mutableListOf<T>()
        var ignored = 0
        for (r in remote) {
            val winner = resolve(local[r.id], r)
            if (winner === r) toWrite += r else ignored++
        }
        return MergeResult(toWrite, ignored)
    }
}

data class MergeResult<T>(
    val toWrite: List<T>,
    val ignoredOlder: Int,
)

/** Délai avant la prochaine tentative d'envoi : 1 s, 2 s, 4 s… jusqu'à 5 min. */
object Backoff {
    const val MAX_DELAY_MS = 5 * 60_000L

    fun delayMs(attempt: Int): Long {
        if (attempt <= 0) return 0
        val exponent = (attempt - 1).coerceAtMost(20)
        return (1_000L shl exponent).coerceAtMost(MAX_DELAY_MS)
    }
}

enum class OutboxOp { UPSERT, DELETE }

data class OutboxEntry(
    val id: Long,
    val table: String,
    val rowId: String,
    val op: OutboxOp,
    val payload: String,
    val createdMs: Long,
    val attempts: Int = 0,
)

object Outbox {
    /** Ne garde que la dernière opération par ligne : inutile d'envoyer des états intermédiaires. */
    fun compact(entries: List<OutboxEntry>): List<OutboxEntry> =
        entries
            .groupBy { it.table to it.rowId }
            .map { (_, list) -> list.maxBy { it.id } }
            .sortedBy { it.id }

    fun batches(
        entries: List<OutboxEntry>,
        size: Int = 100,
    ): List<List<OutboxEntry>> = compact(entries).chunked(size)
}

/** Durée de conservation des suppressions logiques côté serveur. */
const val TOMBSTONE_RETENTION_MS = 30L * 24 * 3_600_000L

/** Un téléphone hors ligne plus longtemps que la conservation des suppressions refait une reprise complète. */
fun needsFullResync(
    lastSyncMs: Long?,
    nowMs: Long,
): Boolean = lastSyncMs == null || nowMs - lastSyncMs >= TOMBSTONE_RETENTION_MS
