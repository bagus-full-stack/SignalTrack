package dev.assami.signaltrack.shared.pro

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.aSocket
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.core.use
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ApiState(
    val running: Boolean = false,
    val lan: Boolean = false,
    val token: String? = null,
    val expiresMs: Long = 0,
)

/** Accès refusé sans jeton, jeton faux ou expiré ; comparaison à durée constante. */
fun apiAuthorized(
    header: String?,
    state: ApiState,
    nowMs: Long,
): Boolean {
    val token = state.token
    val given = header?.removePrefix("Bearer ")
    val live = token != null && nowMs < state.expiresMs
    if (!live || given?.length != token.length) return false
    return given.indices.fold(0) { acc, i -> acc or (given[i].code xor token[i].code) } == 0
}

/** API en lecture seule, arrêtée par défaut, sur la boucle locale sauf choix explicite du réseau local. */
class LocalApi(
    private val now: () -> Long,
    private val newId: () -> String,
    private val devicesJson: suspend () -> String,
    private val eventsJson: suspend () -> String,
) {
    private val _state = MutableStateFlow(ApiState())
    val state: StateFlow<ApiState> = _state.asStateFlow()
    private var server: EmbeddedServer<*, *>? = null

    /** Lève une erreur si le port est pris ; « actif » seulement une fois le port ouvert. */
    suspend fun start(lan: Boolean) {
        stop()
        val current = _state.value
        val token = if (current.token != null && current.expiresMs > now()) current else withNewToken(current)
        val host = if (lan) "0.0.0.0" else "127.0.0.1"
        // Une ouverture de port ratée dans le serveur lève hors de tout appelant : on la teste d'abord,
        // et le gestionnaire retient ce qui passerait entre le test et le démarrage.
        SelectorManager(Dispatchers.Default).use { aSocket(it).tcp().bind(host, PORT).close() }
        val scope = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, _ -> stop() })
        server =
            scope
                .embeddedServer(CIO, port = PORT, host = host) {
                    routing {
                        get("/devices") { call.guarded(devicesJson) }
                        get("/events") { call.guarded(eventsJson) }
                    }
                }.start(wait = false)
        _state.value = token.copy(running = true, lan = lan)
    }

    fun stop() {
        server?.stop(200, 500)
        server = null
        _state.value = _state.value.copy(running = false)
    }

    fun regenerate() {
        _state.value = withNewToken(_state.value)
    }

    fun revoke() {
        stop()
        _state.value = _state.value.copy(token = null, expiresMs = 0)
    }

    private fun withNewToken(s: ApiState) = s.copy(token = (newId() + newId()).replace("-", ""), expiresMs = now() + TOKEN_MS)

    private suspend fun ApplicationCall.guarded(body: suspend () -> String) {
        if (!apiAuthorized(request.header("Authorization"), _state.value, now())) {
            respondText("unauthorized", status = HttpStatusCode.Unauthorized)
        } else {
            respondText(body(), ContentType.Application.Json)
        }
    }

    companion object {
        const val PORT = 8080
        private const val TOKEN_MS = 24 * 3_600_000L
    }
}
