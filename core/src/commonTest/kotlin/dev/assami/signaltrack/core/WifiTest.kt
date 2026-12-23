package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.PlatformCapabilities
import dev.assami.signaltrack.core.model.WifiBand
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.core.wifi.AdviceKind
import dev.assami.signaltrack.core.wifi.ChannelAnalyzer
import dev.assami.signaltrack.core.wifi.WifiAdvisor
import dev.assami.signaltrack.core.wifi.WifiContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WifiTest {
    private fun net(
        ssid: String,
        bssid: String,
        freq: Int,
        rssi: Int?,
    ) = WifiNetwork(ssid, bssid, rssi, freq)

    @Test
    fun channelsAndBands() {
        assertEquals(1, WifiNetwork.channelOf(2412))
        assertEquals(6, WifiNetwork.channelOf(2437))
        assertEquals(13, WifiNetwork.channelOf(2472))
        assertEquals(14, WifiNetwork.channelOf(2484))
        assertEquals(36, WifiNetwork.channelOf(5180))
        assertEquals(149, WifiNetwork.channelOf(5745))
        assertEquals(1, WifiNetwork.channelOf(5955))
        assertNull(WifiNetwork.channelOf(1000))
        assertEquals(WifiBand.GHZ_5, net("a", "b", 5180, -50).band)
        assertEquals(WifiBand.GHZ_6, net("a", "b", 6000, -50).band)
    }

    @Test
    fun bestChannelAvoidsCrowdedOnes() {
        val nearby =
            listOf(
                net("A", "1", 2412, -45),
                net("B", "2", 2412, -50),
                net("C", "3", 2437, -55),
                net("D", "4", 2442, -60),
            )
        assertEquals(11, ChannelAnalyzer.bestChannel(nearby, WifiBand.GHZ_2_4)!!.channel)
    }

    private val crowded =
        listOf(
            net("Voisin1", "v1", 2412, -45),
            net("Voisin2", "v2", 2417, -50),
            net("Voisin3", "v3", 2412, -48),
        )

    @Test
    fun advisorSuggestsAChannelChangeOnAndroid() {
        val me = net("Maison", "m", 2412, -55)
        val advice = WifiAdvisor.advise(WifiContext(me, crowded + me, null, null, PlatformCapabilities.ANDROID))
        val change = advice.first { it.kind == AdviceKind.CHANGE_CHANNEL }
        assertTrue(change.title.contains("11") || change.title.contains("6"))
        assertTrue(change.evidence.isNotBlank(), "chaque conseil cite sa mesure")
    }

    @Test
    fun advisorNeverUsesUnavailableMeasurementsOnIos() {
        // Sur iOS : pas de scan ni de RSSI (F-WAS-05).
        val me = WifiNetwork("Maison", "m", null, null)
        val advice = WifiAdvisor.advise(WifiContext(me, emptyList(), ProbeResult.of(listOf(20.0, 21.0)), null, PlatformCapabilities.IOS))
        assertEquals(listOf(AdviceKind.NONE), advice.map { it.kind })
        assertTrue(advice.single().evidence.contains("non mesurable"))
    }

    @Test
    fun advisorPointsToTheLineWhenSignalIsGood() {
        val me = net("Maison", "m", 5180, -50)
        val probe = ProbeResult.of(listOf(300.0, null, 280.0, 310.0))
        val advice = WifiAdvisor.advise(WifiContext(me, listOf(me), probe, null, PlatformCapabilities.ANDROID))
        assertEquals(AdviceKind.CHECK_LINE, advice.first().kind)
    }

    @Test
    fun advisorSuggests5GhzAndMovingCloser() {
        val me = net("Maison", "m24", 2437, -79)
        val five = net("Maison", "m5", 5180, -65)
        val kinds = WifiAdvisor.advise(WifiContext(me, listOf(me, five), null, null, PlatformCapabilities.ANDROID)).map { it.kind }
        assertTrue(AdviceKind.SWITCH_TO_5GHZ in kinds)
        assertTrue(AdviceKind.MOVE_CLOSER in kinds)
        assertEquals(AdviceKind.MOVE_CLOSER, kinds.first(), "le conseil le plus prioritaire vient en premier")
    }

    @Test
    fun beforeAfterComparison() {
        val text = WifiAdvisor.compare(ProbeResult.of(listOf(100.0)), ProbeResult.of(listOf(40.0)), -78, -60)
        assertTrue(text.contains("+18 dB") && text.contains("-60 ms"), text)
    }
}
