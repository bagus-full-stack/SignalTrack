package dev.assami.signaltrack.shared.demo

import dev.assami.signaltrack.core.demo.DemoLineGenerator
import dev.assami.signaltrack.core.demo.DemoSignalGenerator
import dev.assami.signaltrack.core.line.NetworkType
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.PlatformCapabilities
import dev.assami.signaltrack.core.model.WifiNetwork
import dev.assami.signaltrack.shared.platform.BleScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.GattCharacteristic
import dev.assami.signaltrack.shared.platform.GattService
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.platform.WifiProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlin.random.Random

/**
 * Mode démo (F-DEM) : signaux simulés reproductibles, pour découvrir l'application sans appareil
 * et pour les captures de la fiche des stores. Clairement signalé dans l'interface.
 */
class DemoBleScanner(
    private val clock: Clock,
    private val generator: DemoSignalGenerator = DemoSignalGenerator(),
    private val periodMs: Long = 500,
) : BleScanner {
    override val radioState: StateFlow<RadioState> = MutableStateFlow(RadioState.ON)
    private val start = clock.nowMs()

    override fun advertisements(): Flow<Advertisement> =
        flow {
            while (true) {
                for (ad in generator.tick(start, clock.nowMs())) emit(ad)
                delay(periodMs)
            }
        }

    override suspend fun gattServices(platformId: String) =
        listOf(
            GattService("0000180f-0000-1000-8000-00805f9b34fb", listOf(GattCharacteristic("00002a19-0000-1000-8000-00805f9b34fb", true))),
            GattService(
                "0000180a-0000-1000-8000-00805f9b34fb",
                listOf(GattCharacteristic("00002a29-0000-1000-8000-00805f9b34fb", true)),
            ),
        )

    override suspend fun gattRead(
        platformId: String,
        serviceUuid: String,
        characteristicUuid: String,
    ): ByteArray = if (characteristicUuid.startsWith("00002a19")) byteArrayOf(84) else "Démo".encodeToByteArray()

    override suspend fun readBatteryLevel(platformId: String): Int? =
        generator.devices
            .indexOfFirst { it.platformId == platformId }
            .takeIf { it >= 0 }
            ?.let { 90 - it * 17 }
}

class DemoWifiProvider(
    private val capabilitiesValue: PlatformCapabilities = PlatformCapabilities.ANDROID,
) : WifiProvider {
    private val random = Random(3)
    override val capabilities = capabilitiesValue

    override suspend fun connected() =
        WifiNetwork(
            ssid = "Maison-Démo",
            bssid = "02:00:00:00:00:01",
            rssi = if (capabilities.wifiConnectedRssi) -58 + random.nextInt(-4, 5) else null,
            frequencyMhz = 2437,
            linkSpeedMbps = 144,
            security = "WPA3",
        )

    override suspend fun scan(): List<WifiNetwork> =
        if (!capabilities.wifiScan) {
            emptyList()
        } else {
            listOf(
                connected(),
                WifiNetwork("Voisin-1", "02:00:00:00:00:02", -62, 2437),
                WifiNetwork("Voisin-2", "02:00:00:00:00:03", -70, 2437),
                WifiNetwork("Voisin-3", "02:00:00:00:00:04", -75, 2412),
                WifiNetwork("Maison-Démo-5G", "02:00:00:00:00:05", -66, 5180),
                WifiNetwork("Café", "02:00:00:00:00:06", -84, 5745),
            )
        }
}

class DemoProber(
    private val lines: DemoLineGenerator = DemoLineGenerator(),
) : NetworkProber {
    var outage = false

    override suspend fun probe(
        target: ProbeTarget,
        count: Int,
    ): ProbeResult {
        delay(150)
        return ProbeResult.of(lines.probes(count, outage = outage))
    }

    override fun currentNetworkType() = NetworkType.WIFI

    override fun isOnline() = true
}
