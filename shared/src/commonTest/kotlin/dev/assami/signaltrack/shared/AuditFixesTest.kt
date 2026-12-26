package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.shared.pro.AdLog
import dev.assami.signaltrack.shared.pro.Campaign
import dev.assami.signaltrack.shared.pro.DeviceResult
import dev.assami.signaltrack.shared.pro.LabRecorder
import dev.assami.signaltrack.shared.pro.Mismatch
import dev.assami.signaltrack.shared.pro.mergeInventory
import dev.assami.signaltrack.shared.pro.mismatches
import dev.assami.signaltrack.shared.pro.weakSecurity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuditFixesTest {
    @Test
    fun openAndWepNetworksAreWeak() {
        assertTrue(listOf(null, "", "Ouvert", "WEP").all(::weakSecurity))
        assertFalse(listOf("WPA", "WPA2", "WPA3").any(::weakSecurity))
    }

    @Test
    fun inventoryKeepsFirstSeenAndNotesChannelChange() {
        fun scan(mhz: Int) = listOf(WifiNetwork("box", "aa:bb:cc:dd:ee:ff", -50, mhz, null, "WPA2", null))
        val first = mergeInventory(emptyList(), scan(2412), 100)
        val next = mergeInventory(first, scan(2437), 200).single()
        assertEquals(100L, next.firstSeenMs)
        assertEquals(200L, next.lastSeenMs)
        assertEquals("1 → 6", next.change)
    }

    @Test
    fun campaignsThatDifferAreReported() {
        fun campaign(
            device: String,
            durationMs: Long,
            smoothing: Int,
        ) = Campaign(
            "id",
            name = "c",
            startedMs = 0,
            durationMs = durationMs,
            smoothingSeconds = smoothing,
            devices = listOf(DeviceResult(device, "n", -60.0, 1.0, 100.0, 0, 10)),
        )
        assertEquals(emptyList(), mismatches(campaign("a", 100, 5), campaign("a", 150, 5)))
        assertEquals(Mismatch.entries.toList(), mismatches(campaign("a", 100, 5), campaign("b", 500, 8)))
    }

    @Test
    fun labPauseIsRemovedFromTimeAndSamples() =
        runTest {
            var now = 1_000L
            val lab = LabRecorder { now }
            lab.start(mapOf("p" to "Clés"))
            now = 2_000
            lab.togglePause()
            lab.onAdvertisement(Advertisement("p", null, -60, now))
            now = 7_000
            lab.togglePause()
            now = 8_000
            lab.onAdvertisement(Advertisement("p", null, -60, now))
            assertEquals(2_000L, lab.elapsedMs(lab.run.value))
            assertEquals(
                listOf(3_000L),
                lab.run.value.samples["p"]
                    ?.map { it.atMs },
            )
        }

    @Test
    fun analyserOnlyKeepsWantedDevices() =
        runTest {
            val log = AdLog { it == "mine" }
            log.onAdvertisement(Advertisement("other", null, -60, 1))
            log.onAdvertisement(Advertisement("mine", null, -60, 2))
            assertEquals(setOf("mine"), log.entries.value.keys)
        }
}
