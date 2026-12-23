package dev.assami.signaltrack.shared.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Accès réseau à la base (RPC sync_push / sync_pull et upsert des tables en ajout seul). */
interface RemoteSync {
    suspend fun push(
        table: String,
        rows: JsonArray,
    ): Int

    suspend fun pull(
        table: String,
        afterTs: String?,
        afterId: String?,
        limit: Int = 500,
    ): List<JsonObject>

    suspend fun upsert(
        table: String,
        rows: JsonArray,
        onConflict: String,
    )
}

/** Erreur côté serveur, avec le code renvoyé par les fonctions (cahier des charges, annexe C). */
class BackendException(
    val status: Int,
    val code: String,
    message: String,
) : Exception(message) {
    val retryable: Boolean get() = status == 0 || status == 429 || status >= 500
}

data class VersionPolicy(
    val minSupported: String,
    val latest: String,
)

data class Sighting(
    val sentinelDeviceId: String,
    val seenAtMs: Long,
    val proximity: Int?,
)

data class ShareLinkResult(
    val id: String,
    val url: String,
    val expiresAtMs: Long,
)

/** Fonctions serveur (Edge Functions). */
interface ServerApi {
    suspend fun registerPushToken(
        appDeviceId: String,
        platform: String,
        token: String,
    )

    /** Retrait du jeton à la déconnexion (F-SEN-04), protégé par RLS. */
    suspend fun deletePushToken(appDeviceId: String)

    suspend fun heartbeat(
        appDeviceId: String,
        batteryPercent: Int?,
        charging: Boolean?,
        appVersion: String?,
    )

    /** Renvoie l'identifiant de l'événement, ou null si le serveur l'a supprimé (vu par une autre sentinelle). */
    suspend fun sentinelEvent(
        idempotencyKey: String,
        sentinelId: String,
        trackedDeviceId: String?,
        type: String,
        occurredAtIso: String,
    ): String?

    suspend fun ackNotification(
        notificationId: String,
        seen: Boolean = false,
    )

    suspend fun uploadExport(
        userId: String,
        fileId: String,
        extension: String,
        mimeType: String,
        bytes: ByteArray,
    ): String

    suspend fun createShareLink(
        storagePath: String,
        ttl: String,
    ): ShareLinkResult

    suspend fun revokeShareLink(id: String)

    suspend fun minVersion(platform: String): VersionPolicy?

    suspend fun appleToken(authorizationCode: String)

    suspend fun deleteAccount()

    /** Jeton Google à révoquer à la suppression du compte (F-ACC-10). */
    suspend fun googleToken(token: String)

    /** F-DAT-04 : efface toutes les données du compte sur le serveur, sans supprimer le compte. */
    suspend fun eraseData()

    /** Liens non révoqués et non expirés (lecture protégée par RLS). */
    suspend fun activeShareLinks(): List<ShareLinkResult>

    /** 10 dernières détections d'un appareil par les sentinelles (F-SEN-14). */
    suspend fun sightings(trackedDeviceId: String): List<Sighting>

    suspend fun featureFlags(platform: String): Map<String, Int>
}
