package dev.assami.signaltrack.shared.platform.kable

import com.juul.kable.Filter
import com.juul.kable.Peripheral
import com.juul.kable.PlatformAdvertisement
import com.juul.kable.Scanner
import com.juul.kable.WriteType
import com.juul.kable.characteristicOf
import com.juul.kable.read
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.sentinel.BleBattery
import dev.assami.signaltrack.shared.platform.BleScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.GattCharacteristic
import dev.assami.signaltrack.shared.platform.GattService
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.shared.platform.ScanTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Scan BLE commun Android / iOS avec Kable. Aucune connexion n'est ouverte, sauf la lecture
 * ponctuelle de la batterie demandée par l'utilisateur (service 0x180F, lecture seule).
 */
@OptIn(ExperimentalUuidApi::class, ExperimentalCoroutinesApi::class)
class KableBleScanner(
    private val clock: Clock,
    scope: CoroutineScope,
    /** Filtres du scan ; liste vide : tout écouter. Voir `screenOffScan` sur Android. */
    private val targets: Flow<List<ScanTarget>> = flowOf(emptyList()),
    private val radio: () -> RadioState,
) : BleScanner {
    private val seen = HashMap<String, PlatformAdvertisement>()

    // Relu périodiquement : couvre aussi une autorisation accordée après le démarrage.
    override val radioState: StateFlow<RadioState> =
        flow {
            while (true) {
                delay(RADIO_POLL_MS)
                emit(radio())
            }
        }.stateIn(scope, SharingStarted.Eagerly, radio())

    private fun scanFor(wanted: List<ScanTarget>) =
        Scanner {
            if (wanted.isNotEmpty()) {
                filters {
                    wanted.forEach { t ->
                        match {
                            address = t.address
                            t.manufacturerId?.let { manufacturerData = listOf(Filter.ManufacturerData(it)) }
                            t.serviceUuid?.let { services = listOf(Uuid.parse(it)) }
                        }
                    }
                }
            }
        }.advertisements

    override fun advertisements(): Flow<Advertisement> =
        targets
            .distinctUntilChanged()
            .flatMapLatest { wanted ->
                val scan = scanFor(wanted)
                if (wanted.isEmpty()) {
                    scan
                } else {
                    // Écran éteint, certains téléphones suspendent un scan au bout d'environ une minute :
                    // on le relance avant, sans dépasser 5 démarrages en 30 s (limite d'Android).
                    flow {
                        while (true) withTimeoutOrNull(RESTART_MS) { emitAll(scan) }
                    }
                }
            }
            // Bluetooth éteint, autorisation retirée : Kable lève. On attend puis on reprend le scan.
            .retryWhen { cause, _ ->
                delay(SCAN_RETRY_MS)
                cause is Exception
            }.map { a ->
                val id = a.identifier.toString()
                seen[id] = a
                Advertisement(
                    platformId = id,
                    name = a.name ?: a.peripheralName,
                    rssi = a.rssi,
                    timestampMs = clock.nowMs(),
                    txPower = a.txPower,
                    serviceUuids = a.uuids.map { it.toString() },
                    manufacturerId = a.manufacturerData?.code,
                    manufacturerData = a.manufacturerData?.data?.toHexString(),
                    serviceData = a.uuids.mapNotNull { u -> a.serviceData(u)?.let { u.toString() to it.toHexString() } }.toMap(),
                )
            }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    override suspend fun ring(platformId: String): Boolean {
        val ad = seen[platformId] ?: return false
        val peripheral = Peripheral(ad)
        val alert = characteristicOf(Uuid.parse(ALERT_SERVICE), Uuid.parse(ALERT_LEVEL))
        return try {
            withTimeoutOrNull(RING_TIMEOUT_MS) {
                peripheral.connect()
                peripheral.write(alert, byteArrayOf(ALERT_HIGH), WriteType.WithoutResponse)
                delay(RING_MS)
                peripheral.write(alert, byteArrayOf(0), WriteType.WithoutResponse)
                true
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Service absent, connexion refusée : l'appareil ne sait pas sonner.
            false
        } finally {
            peripheral.disconnect()
        }
    }

    override suspend fun readBatteryLevel(platformId: String): Int? {
        val ad = seen[platformId] ?: return null
        val peripheral = Peripheral(ad)
        return try {
            withTimeoutOrNull(10_000) {
                peripheral.connect()
                val bytes = peripheral.read(characteristicOf(Uuid.parse(BATTERY_SERVICE), Uuid.parse(BATTERY_LEVEL)))
                BleBattery.parse(bytes)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { peripheral.disconnect() }
        }
    }

    override suspend fun gattServices(platformId: String): List<GattService> =
        connected(platformId) { peripheral ->
            peripheral.services.value.orEmpty().map { s ->
                GattService(
                    s.serviceUuid.toString(),
                    s.characteristics.map { GattCharacteristic(it.characteristicUuid.toString(), it.properties.read) },
                )
            }
        }.orEmpty()

    override suspend fun gattRead(
        platformId: String,
        serviceUuid: String,
        characteristicUuid: String,
    ): ByteArray? = connected(platformId) { it.read(characteristicOf(Uuid.parse(serviceUuid), Uuid.parse(characteristicUuid))) }

    /** F-BAT-03 : connexion brève, déconnexion immédiate, aucune écriture. */
    private suspend fun <T> connected(
        platformId: String,
        block: suspend (Peripheral) -> T,
    ): T? {
        val ad = seen[platformId] ?: return null
        val peripheral = Peripheral(ad)
        return try {
            withTimeoutOrNull(10_000) {
                peripheral.connect()
                block(peripheral)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { peripheral.disconnect() }
        }
    }

    companion object {
        private const val RADIO_POLL_MS = 2_000L
        private const val SCAN_RETRY_MS = 5_000L
        const val BATTERY_SERVICE = "0000180f-0000-1000-8000-00805f9b34fb"
        const val BATTERY_LEVEL = "00002a19-0000-1000-8000-00805f9b34fb"
        const val ALERT_SERVICE = "00001802-0000-1000-8000-00805f9b34fb"
        const val ALERT_LEVEL = "00002a06-0000-1000-8000-00805f9b34fb"
        const val ALERT_HIGH: Byte = 2
        const val RESTART_MS = 20_000L
        const val RING_MS = 5_000L
        const val RING_TIMEOUT_MS = 15_000L
    }
}
