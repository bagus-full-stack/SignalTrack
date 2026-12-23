package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.line.EpisodeKind
import dev.assami.signaltrack.core.line.LineEpisode
import dev.assami.signaltrack.core.line.LineMonitor
import dev.assami.signaltrack.core.line.LineSample
import dev.assami.signaltrack.core.line.OutageCause
import dev.assami.signaltrack.core.line.conclude
import dev.assami.signaltrack.core.model.WifiBand
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.core.wifi.ChannelAnalyzer
import dev.assami.signaltrack.shared.engine.WifiAssistantService
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.store.InMemoryLocalStore
import dev.assami.signaltrack.shared.store.Repository
import dev.assami.signaltrack.shared.util.LocalTime
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpecGapsTest {
    @AfterTest fun french() {
        L10n.english = false
    }

    @Test fun numbersAndDatesFollowLanguage() {
        L10n.english = false
        assertEquals("2,4", L10n.decimal(2.4))
        assertEquals("02/01/1970 00:00", LocalTime.dateTime(86_400_000, TimeZone.UTC))
        L10n.english = true
        assertEquals("2.4", L10n.decimal(2.4))
        assertEquals("1970-01-02 00:00", LocalTime.dateTime(86_400_000, TimeZone.UTC))
    }

    @Test fun conclusionCitesWifiChannel() {
        val episode = LineEpisode(EpisodeKind.OUTAGE, 0, 1_000, OutageCause.UNKNOWN)
        val text = LineMonitor().conclude(episode, listOf(LineSample(0, null, 100.0, null, channel = 6)), 2_000)
        assertTrue(text.endsWith("Canal Wi-Fi : 6."), text)
    }

    @Test fun wifiChangeWhileClosedIsLogged() =
        runTest {
            val clock = FakeClock()
            val store = InMemoryLocalStore()
            val repo = Repository(store, clock, SeqIds())
            val wifi = FakeWifi()

            fun service() = WifiAssistantService(wifi, FakeProber(), repo, clock, { ProbeTarget.CONTROL })
            service().sample()
            wifi.network = WifiNetwork("Bureau", "cc:dd", -60, 2437)
            service().sample()
            assertEquals(listOf(JournalType.WIFI_CHANGED), store.journal().map { it.type })
        }

    @Test fun sixGhzChannelsAreAnalysed() {
        val nearby = listOf(WifiNetwork("a", "b", -50, 5975))
        assertTrue(ChannelAnalyzer.load(nearby, WifiBand.GHZ_6).any { it.channel == 5 && it.score > 0 })
        assertEquals(21, ChannelAnalyzer.bestChannel(nearby, WifiBand.GHZ_6)?.channel)
        assertTrue(ChannelAnalyzer.load(emptyList(), WifiBand.GHZ_6).isEmpty())
    }
}
