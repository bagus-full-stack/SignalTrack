package dev.assami.signaltrack.shared.platform.ktor

import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.NetworkStatus
import dev.assami.signaltrack.shared.platform.ProbeTarget
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.head
import io.ktor.client.request.header
import kotlinx.coroutines.delay
import kotlin.time.TimeSource

/**
 * Sondes de ligne (section 5.16) : requêtes HEAD légères (≈ 1 Ko chacune), espacées de 1 s.
 * Le temps mesuré inclut l'établissement de connexion la première fois, puis réutilise la connexion.
 */
class KtorProber(
    private val http: HttpClient,
    private val network: NetworkStatus,
) : NetworkProber {
    override suspend fun probe(
        target: ProbeTarget,
        count: Int,
    ): ProbeResult {
        val url = "https://${target.host}${if (target.port == 443) "" else ":${target.port}"}${target.path}"
        val rtts =
            (0 until count).map { i ->
                if (i > 0) delay(1_000) // F-NET-06 : au plus une sonde par seconde
                val mark = TimeSource.Monotonic.markNow()
                runCatching {
                    http.head(url) {
                        header("Cache-Control", "no-cache")
                        timeout {
                            requestTimeoutMillis = 3_000
                            connectTimeoutMillis = 3_000
                        }
                    }
                    mark.elapsedNow().inWholeMicroseconds / 1000.0
                }.getOrNull()
            }
        return ProbeResult.of(rtts)
    }

    override fun currentNetworkType() = network.type()

    override fun isOnline() = network.isOnline()

    companion object {
        fun client(base: HttpClient) = base.config { install(HttpTimeout) }
    }
}
