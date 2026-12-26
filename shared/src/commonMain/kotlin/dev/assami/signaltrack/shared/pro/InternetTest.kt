package dev.assami.signaltrack.shared.pro

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeout
import kotlin.time.TimeSource

enum class CheckState { OK, FAILED, UNKNOWN }

/**
 * Débit et connectivité. Les octets de test passent par speed.cloudflare.com, uniquement sur demande
 * de l'utilisateur : ce tiers voit l'adresse IP publique, rien d'autre n'est envoyé.
 */
class InternetTest(
    private val client: HttpClient = HttpClient(),
    private val host: String = HOST,
    private val portalUrl: String = PORTAL,
) {
    suspend fun tls(): CheckState = check { client.get("$host/__down?bytes=0").status.isSuccess() }

    suspend fun captivePortal(): CheckState = check { client.get(portalUrl).status.value == 204 }

    private suspend fun check(block: suspend () -> Boolean): CheckState =
        try {
            withTimeout(5_000) { if (block()) CheckState.OK else CheckState.FAILED }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            CheckState.UNKNOWN
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            CheckState.FAILED
        }

    /** Mbit/s. */
    suspend fun download(): Double =
        measure {
            client
                .get("$host/__down?bytes=$DOWN_BYTES")
                .also { check(it.status.isSuccess()) }
                .readRawBytes()
                .size
        }

    suspend fun upload(): Double =
        measure {
            val body = ByteArray(UP_BYTES)
            check(client.post("$host/__up") { setBody(body) }.status.isSuccess())
            body.size
        }

    private suspend fun measure(transfer: suspend () -> Int): Double {
        val start = TimeSource.Monotonic.markNow()
        val bytes = withTimeout(60_000) { transfer() }
        return bytes * 8.0 / 1_000 / start.elapsedNow().inWholeMilliseconds.coerceAtLeast(1)
    }

    companion object {
        private const val HOST = "https://speed.cloudflare.com"
        private const val PORTAL = "https://connectivitycheck.gstatic.com/generate_204"
        const val DOWN_BYTES = 10_000_000
        const val UP_BYTES = 5_000_000
    }
}
