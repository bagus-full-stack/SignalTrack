package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.pro.CheckState
import dev.assami.signaltrack.shared.pro.InternetTest
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InternetCheckTest {
    /** Contre un serveur local : ni réseau externe ni bibliothèque de simulation. */
    @Test
    fun checksAndThroughput() =
        runBlocking {
            val server =
                embeddedServer(CIO, port = 0, host = "127.0.0.1") {
                    routing {
                        get("/__down") { call.respondBytes(ByteArray(1_000)) }
                        post("/__up") { call.respond(HttpStatusCode.OK) }
                        get("/portal") { call.respond(HttpStatusCode.NoContent) }
                    }
                }.start(wait = false)
            try {
                val url = "http://127.0.0.1:${server.engine.resolvedConnectors().first().port}"
                val test = InternetTest(host = url, portalUrl = "$url/portal")
                assertEquals(CheckState.OK, test.tls())
                assertEquals(CheckState.OK, test.captivePortal())
                // Un portail captif répond 200 au lieu du 204 attendu.
                assertEquals(CheckState.FAILED, InternetTest(host = url, portalUrl = "$url/__down").captivePortal())
                assertTrue(test.download() > 0)
                assertTrue(test.upload() > 0)
            } finally {
                server.stop()
            }
        }
}
