package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.pro.CheckState
import dev.assami.signaltrack.shared.pro.InternetTest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InternetCheckTest {
    private fun test(status: HttpStatusCode) = InternetTest(HttpClient(MockEngine { respond(ByteArray(1_000), status) }))

    @Test
    fun checksAndThroughput() =
        runTest {
            // Temps réel : sous le temps virtuel, les délais limites expirent avant la réponse.
            withContext(Dispatchers.Default) {
                val ok = test(HttpStatusCode.OK)
                assertEquals(CheckState.OK, ok.tls())
                // Un portail captif répond 200 au lieu du 204 attendu.
                assertEquals(CheckState.FAILED, ok.captivePortal())
                assertEquals(CheckState.OK, test(HttpStatusCode.NoContent).captivePortal())
                assertTrue(ok.download() > 0)
                assertTrue(ok.upload() > 0)
            }
        }
}
