package dev.assami.signaltrack.shared.platform.kable

import com.juul.kable.Bluetooth
import com.juul.kable.Peripheral
import com.juul.kable.PlatformAdvertisement
import com.juul.kable.Scanner
import com.juul.kable.characteristicOf
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.sentinel.BleBattery
import dev.assami.signaltrack.shared.platform.BleScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.RadioState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Scan BLE commun Android / iOS avec Kable. Aucune connexion n'est ouverte, sauf la lecture
 * ponctuelle de la batterie demandée par l'utilisateur (service 0x180F, lecture seule).
 */
@OptIn(ExperimentalUuidApi::class)
class KableBleScanner(
    private val clock: Clock,
    scope: CoroutineScope,
) : BleScanner {
    private val seen = HashMap<String, PlatformAdvertisement>()

    // shortcut: API dépréciée par Kable, à remplacer par une détection par plateforme à sa suppression.
    @Suppress("DEPRECATION_ERROR")
    override val radioState: StateFlow<RadioState> =
        Bluetooth.availability
            .map {
                when (it) {
                    is Bluetooth.Availability.Available -> {
                        RadioState.ON
                    }

                    is Bluetooth.Availability.Unavailable -> {
                        val reason = it.reason.toString().lowercase()
                        when {
                            "unauthor" in reason || "denied" in reason -> RadioState.UNAUTHORIZED
                            "unsupported" in reason -> RadioState.UNSUPPORTED
                            else -> RadioState.OFF
                        }
                    }
                }
            }.stateIn(scope, SharingStarted.Eagerly, RadioState.ON)

    override fun advertisements(): Flow<Advertisement> =
        Scanner().advertisements.map { a ->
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
            )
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

    companion object {
        const val BATTERY_SERVICE = "0000180f-0000-1000-8000-00805f9b34fb"
        const val BATTERY_LEVEL = "00002a19-0000-1000-8000-00805f9b34fb"
    }
}
