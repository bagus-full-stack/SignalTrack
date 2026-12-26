package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.pro.LocalApi
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalApiPortTest {
    private fun status(
        path: String,
        token: String?,
    ): Int {
        val connection = URL("http://127.0.0.1:${LocalApi.PORT}/$path").openConnection() as HttpURLConnection
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        return connection.responseCode
    }

    @Test
    fun busyPortFailsCleanlyThenAFreePortStarts() {
        val uncaught = mutableListOf<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        val api = LocalApi({ 0 }, { "abc" }, { "" }, { "" })
        try {
            ServerSocket(LocalApi.PORT, 1, InetAddress.getByName("127.0.0.1")).use {
                assertNotNull(runCatching { runBlocking { api.start(false) } }.exceptionOrNull())
                Thread.sleep(500)
                assertFalse(api.state.value.running)
            }
            runBlocking { api.start(false) }
            assertTrue(api.state.value.running)
            assertNull(uncaught.firstOrNull())
            val token = api.state.value.token
            assertEquals(401, status("devices", null))
            assertEquals(200, status("devices", token))
            assertEquals(200, status("events", token))
            api.revoke()
            assertNull(api.state.value.token)
        } finally {
            api.stop()
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }
}
