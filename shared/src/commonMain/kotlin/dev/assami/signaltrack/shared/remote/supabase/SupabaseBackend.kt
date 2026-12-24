package dev.assami.signaltrack.shared.remote.supabase

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.shared.auth.Account
import dev.assami.signaltrack.shared.auth.AuthService
import dev.assami.signaltrack.shared.auth.AuthState
import dev.assami.signaltrack.shared.auth.SocialProvider
import dev.assami.signaltrack.shared.remote.BackendException
import dev.assami.signaltrack.shared.remote.RemoteSync
import dev.assami.signaltrack.shared.remote.ServerApi
import dev.assami.signaltrack.shared.remote.ShareLinkResult
import dev.assami.signaltrack.shared.remote.Sighting
import dev.assami.signaltrack.shared.remote.VersionPolicy
import dev.assami.signaltrack.shared.remote.serverMessage
import dev.assami.signaltrack.shared.util.IsoTime
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Apple
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.providers.builtin.OTP
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class BackendConfig(
    val url: String,
    val anonKey: String,
    /** Identifiant OAuth « Web » de Google : audience du jeton natif Android. */
    val googleServerClientId: String?,
    val deepLinkScheme: String = "signaltrack",
    val deepLinkHost: String = "auth",
)

/** Client Supabase unique de l'application. */
fun createBackendClient(config: BackendConfig): SupabaseClient =
    createSupabaseClient(config.url, config.anonKey) {
        install(Auth) {
            scheme = config.deepLinkScheme
            host = config.deepLinkHost
            alwaysAutoRefresh = true
        }
        install(Postgrest) { defaultSchema = "signaltrack" }
        install(Functions)
        install(Storage)
    }

/** Synchronisation par RPC (sync_push / sync_pull) et upsert PostgREST protégé par RLS. */
class SupabaseRemoteSync(
    private val client: SupabaseClient,
) : RemoteSync {
    override suspend fun push(
        table: String,
        rows: JsonArray,
    ): Int =
        mapErrors {
            client.postgrest
                .rpc(
                    "sync_push",
                    buildJsonObject {
                        put("p_table", table)
                        put("p_rows", rows)
                    },
                ).decodeAs<JsonElement>()
                .jsonPrimitive.int
        }

    override suspend fun pull(
        table: String,
        afterTs: String?,
        afterId: String?,
        limit: Int,
    ): List<JsonObject> =
        mapErrors {
            client.postgrest
                .rpc(
                    "sync_pull",
                    buildJsonObject {
                        put("p_table", table)
                        put("p_after_ts", afterTs)
                        put("p_after_id", afterId)
                        put("p_limit", limit)
                    },
                ).decodeAs<JsonElement>()
                .jsonArray
                .map { it.jsonObject }
        }

    override suspend fun upsert(
        table: String,
        rows: JsonArray,
        onConflict: String,
    ) = mapErrors {
        client.from(table).upsert(rows.map { it.jsonObject }) {
            this.onConflict = onConflict
            ignoreDuplicates = false
        }
        Unit
    }
}

/** Fonctions serveur appelées avec le jeton de session courant. */
@OptIn(io.github.jan.supabase.annotations.SupabaseInternal::class)
class SupabaseServerApi(
    private val client: SupabaseClient,
    private val functionsBaseUrl: String,
    private val http: HttpClient = client.httpClient.httpClient,
) : ServerApi {
    private val json = Json { ignoreUnknownKeys = true }

    @Suppress("SwallowedException", "ThrowsCount")
    private suspend fun call(
        name: String,
        method: HttpMethod = HttpMethod.Post,
        body: JsonObject? = null,
        headers: Map<String, String> = emptyMap(),
        authenticated: Boolean = true,
    ): String {
        val response: HttpResponse =
            try {
                http.request("$functionsBaseUrl/$name") {
                    this.method = method
                    header("apikey", client.supabaseKey)
                    if (authenticated) {
                        val token = client.auth.currentAccessTokenOrNull() ?: throw BackendException(401, "unauthorized", L10n.t(SharedStrings.sessionExpired))
                        header("Authorization", "Bearer $token")
                    }
                    headers.forEach { (k, v) -> header(k, v) }
                    if (body != null) {
                        contentType(ContentType.Application.Json)
                        setBody(body.toString())
                    }
                }
            } catch (e: IOException) {
                throw BackendException(0, "network", L10n.t(SharedStrings.networkUnavailable))
            }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            val err = runCatching { json.parseToJsonElement(text).jsonObject["error"]!!.jsonObject }.getOrNull()
            val code = err?.get("code")?.jsonPrimitive?.content ?: "http_${response.status.value}"
            throw BackendException(response.status.value, code, serverMessage(code))
        }
        return text
    }

    private fun obj(text: String) = if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject

    override suspend fun registerPushToken(
        appDeviceId: String,
        platform: String,
        token: String,
    ) {
        call(
            "register-push-token",
            body =
                buildJsonObject {
                    put("app_device_id", appDeviceId)
                    put("platform", platform)
                    put("token", token)
                },
        )
    }

    override suspend fun heartbeat(
        appDeviceId: String,
        batteryPercent: Int?,
        charging: Boolean?,
        appVersion: String?,
    ) {
        call(
            "heartbeat",
            body =
                buildJsonObject {
                    put("app_device_id", appDeviceId)
                    put("battery_percent", batteryPercent)
                    put("charging", charging)
                    put("app_version", appVersion)
                },
        )
    }

    override suspend fun sentinelEvent(
        idempotencyKey: String,
        sentinelId: String,
        trackedDeviceId: String?,
        type: String,
        occurredAtIso: String,
    ): String? {
        val r =
            obj(
                call(
                    "sentinel-event",
                    headers = mapOf("Idempotency-Key" to idempotencyKey),
                    body =
                        buildJsonObject {
                            put("sentinel_device_id", sentinelId)
                            put("tracked_device_id", trackedDeviceId)
                            put("type", type)
                            put("occurred_at", occurredAtIso)
                        },
                ),
            )
        return r["event_id"]?.jsonPrimitive?.content
    }

    override suspend fun ackNotification(
        notificationId: String,
        seen: Boolean,
    ) {
        call(
            "ack-notification",
            body =
                buildJsonObject {
                    put("notification_id", notificationId)
                    put("seen", seen)
                },
        )
    }

    override suspend fun uploadExport(
        userId: String,
        fileId: String,
        extension: String,
        mimeType: String,
        bytes: ByteArray,
    ): String =
        mapErrors {
            val path = "$userId/$fileId.$extension"
            client.storage.from("signaltrack-exports").upload(path, bytes) {
                upsert = false
                contentType = ContentType.parse(mimeType)
            }
            path
        }

    override suspend fun createShareLink(
        storagePath: String,
        ttl: String,
    ): ShareLinkResult {
        val r =
            obj(
                call(
                    "share-link",
                    body =
                        buildJsonObject {
                            put("storage_path", storagePath)
                            put("ttl", ttl)
                        },
                ),
            )
        return ShareLinkResult(
            r["id"]!!.jsonPrimitive.content,
            r["url"]!!.jsonPrimitive.content,
            IsoTime.parse(r["expires_at"]!!.jsonPrimitive.content) ?: 0,
        )
    }

    override suspend fun revokeShareLink(id: String) {
        call("share-link/$id", HttpMethod.Delete)
    }

    override suspend fun minVersion(platform: String): VersionPolicy? {
        val r = obj(call("min-version?platform=$platform", HttpMethod.Get, authenticated = false))
        return VersionPolicy(r["min_supported"]!!.jsonPrimitive.content, r["latest"]!!.jsonPrimitive.content)
    }

    override suspend fun googleToken(token: String) {
        call(
            "apple-token",
            body =
                buildJsonObject {
                    put("provider", "google")
                    put("token", token)
                },
        )
    }

    override suspend fun appleToken(authorizationCode: String) {
        call("apple-token", body = buildJsonObject { put("authorization_code", authorizationCode) })
    }

    override suspend fun activeShareLinks(): List<ShareLinkResult> =
        mapErrors {
            client.from("share_link").select().decodeList<JsonObject>().mapNotNull {
                val revoked = it["revoked_at"]?.jsonPrimitive?.content
                val expires = IsoTime.parse(it["expires_at"]!!.jsonPrimitive.content) ?: 0
                if (revoked != null && revoked != "null") {
                    null
                } else {
                    ShareLinkResult(it["id"]!!.jsonPrimitive.content, "", expires)
                }
            }
        }

    override suspend fun sightings(trackedDeviceId: String): List<Sighting> =
        mapErrors {
            client
                .from("sighting_history")
                .select {
                    filter { eq("tracked_device_id", trackedDeviceId) }
                    order("seen_at", Order.DESCENDING)
                    limit(10)
                }.decodeList<JsonObject>()
                .map {
                    Sighting(
                        it["sentinel_device_id"]!!.jsonPrimitive.content,
                        IsoTime.parse(it["seen_at"]!!.jsonPrimitive.content) ?: 0,
                        it["proximity"]?.jsonPrimitive?.content?.toIntOrNull(),
                    )
                }
        }

    override suspend fun deletePushToken(appDeviceId: String) =
        mapErrors {
            client.from("device_token").delete { filter { eq("app_device_id", appDeviceId) } }
            Unit
        }

    override suspend fun eraseData() {
        call("data-erase", body = buildJsonObject { put("confirmation", "DELETE") })
    }

    override suspend fun deleteAccount() {
        call("account-delete", body = buildJsonObject { put("confirmation", "DELETE") })
    }

    override suspend fun featureFlags(platform: String): Map<String, Int> =
        mapErrors {
            client
                .from("feature_flag")
                .select()
                .decodeList<JsonObject>()
                .filter {
                    val p = it["platform"]?.jsonPrimitive?.content
                    p == null || p == "null" || p == platform
                }.associate { it["key"]!!.jsonPrimitive.content to (it["percentage"]?.jsonPrimitive?.int ?: 0) }
        }
}

/** Comptes : e-mail, Google, Apple (les boutons natifs passent par ComposeAuth dans l'interface). */
class SupabaseAuthService(
    val client: SupabaseClient,
    private val api: ServerApi,
    scope: CoroutineScope,
) : AuthService {
    init {
        // Après un parcours navigateur Google, le jeton est confié au serveur (chiffré) pour pouvoir le révoquer.
        scope.launch {
            client.auth.sessionStatus.map { (it as? SessionStatus.Authenticated)?.session }.collect { session ->
                val token = session?.providerRefreshToken ?: return@collect
                if (session.user?.identities?.any { it.provider == "google" } == true) runCatching { api.googleToken(token) }
            }
        }
    }

    override val state: StateFlow<AuthState> =
        client.auth.sessionStatus
            .map { s ->
                when (s) {
                    is SessionStatus.Authenticated -> {
                        val u = s.session.user
                        AuthState.SignedIn(Account(u?.id ?: "", u?.email, u?.identities?.map { it.provider } ?: emptyList()))
                    }

                    is SessionStatus.Initializing -> {
                        AuthState.Loading
                    }

                    else -> {
                        AuthState.Guest
                    }
                }
            }.stateIn(scope, SharingStarted.Eagerly, AuthState.Loading)

    override suspend fun signInWithEmail(
        email: String,
        password: String,
    ) = mapErrors {
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
    }

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
    ) = mapErrors {
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        Unit
    }

    override suspend fun sendPasswordReset(email: String) = mapErrors { client.auth.resetPasswordForEmail(email.trim()) }

    override suspend fun resetPassword(
        email: String,
        code: String,
        newPassword: String,
    ) = mapErrors {
        client.auth.verifyEmailOtp(type = OtpType.Email.RECOVERY, email = email.trim(), token = code.trim())
        client.auth.updateUser { password = newPassword }
        Unit
    }

    /** Parcours navigateur (iOS → Google, et repli quand la connexion native n'est pas disponible). */
    override suspend fun signInWith(provider: SocialProvider) =
        mapErrors {
            when (provider) {
                // Accès hors ligne : le jeton d'actualisation permet la révocation à la suppression (F-ACC-10).
                SocialProvider.GOOGLE -> {
                    client.auth.signInWith(Google) {
                        queryParams["access_type"] = "offline"
                        queryParams["prompt"] = "consent"
                    }
                }

                SocialProvider.APPLE -> {
                    client.auth.signInWith(Apple)
                }
            }
        }

    override suspend fun signInWithIdToken(
        provider: SocialProvider,
        idToken: String,
        rawNonce: String?,
        authorizationCode: String?,
    ) {
        mapErrors {
            client.auth.signInWith(IDToken) {
                this.idToken = idToken
                this.provider = if (provider == SocialProvider.APPLE) Apple else Google
                this.nonce = rawNonce
            }
        }
        if (provider == SocialProvider.APPLE && authorizationCode != null) runCatching { api.appleToken(authorizationCode) }
    }

    override suspend fun sendMagicLink(email: String) =
        mapErrors {
            client.auth.signInWith(OTP) { this.email = email.trim() }
        }

    override suspend fun linkProvider(provider: SocialProvider) =
        mapErrors {
            client.auth.linkIdentity(if (provider == SocialProvider.APPLE) Apple else Google)
            Unit
        }

    override suspend fun unlinkProvider(provider: String) =
        mapErrors {
            val identities = client.auth.currentIdentitiesOrNull().orEmpty()
            val identity = identities.firstOrNull { it.provider == provider }
            if (identity != null && identities.size > 1) {
                client.auth.unlinkIdentity(identity.identityId!!)
                client.auth.refreshCurrentSession()
            }
        }

    override suspend fun signOut() = mapErrors { client.auth.signOut() }

    override suspend fun deleteAccount() {
        api.deleteAccount()
        runCatching { client.auth.signOut() }
    }

    override suspend fun storeGoogleToken(token: String) = api.googleToken(token)

    override fun accessToken(): String? = client.auth.currentAccessTokenOrNull()
}

@Suppress("SwallowedException", "TooGenericExceptionCaught")
internal suspend fun <T> mapErrors(block: suspend () -> T): T =
    try {
        block()
    } catch (e: RestException) {
        throw BackendException(e.statusCode, e.error, serverMessage(e.error))
    } catch (e: BackendException) {
        throw e
    } catch (e: IOException) {
        throw BackendException(0, "network", L10n.t(SharedStrings.networkUnavailable))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        throw BackendException(0, "network", L10n.t(SharedStrings.networkUnavailable))
    }
