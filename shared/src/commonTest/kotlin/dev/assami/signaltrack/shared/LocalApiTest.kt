package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.pro.ApiState
import dev.assami.signaltrack.shared.pro.apiAuthorized
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalApiTest {
    private val state = ApiState(running = true, token = "secret", expiresMs = 1_000)

    @Test
    fun onlyTheCurrentUnexpiredTokenOpens() {
        assertTrue(apiAuthorized("Bearer secret", state, 999))
        assertFalse(apiAuthorized("Bearer secret", state, 1_000))
        assertFalse(apiAuthorized("Bearer secreT", state, 0))
        assertFalse(apiAuthorized(null, state, 0))
        assertFalse(apiAuthorized("Bearer secret", state.copy(token = null), 0))
    }
}
