package dev.assami.signaltrack.shared

import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.platform.kable.KableBleScanner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class KableBleScannerTest {
    /** Le scanner est construit au lancement de l'application : il ne doit rien lever, et suivre la radio. */
    @Test
    fun constructsAndFollowsRadioState() =
        runTest {
            var radio = RadioState.OFF
            val clock =
                object : Clock {
                    override fun nowMs() = 0L

                    override fun minuteOfDay(epochMs: Long) = 0
                }
            val scanner = KableBleScanner(clock, backgroundScope) { radio }
            assertEquals(RadioState.OFF, scanner.radioState.value)
            radio = RadioState.ON
            advanceTimeBy(2_500)
            assertEquals(RadioState.ON, scanner.radioState.value)
        }
}
