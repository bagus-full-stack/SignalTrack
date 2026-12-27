package dev.assami.signaltrack.shared.platform.ios

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.cash.sqldelight.driver.native.wrapConnection
import co.touchlab.sqliter.DatabaseConfiguration
import dev.assami.signaltrack.db.SignalDatabase
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.GeoPoint
import dev.assami.signaltrack.shared.platform.LocationProvider
import dev.assami.signaltrack.shared.platform.RadioState
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBManager
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.CoreBluetooth.CBManagerStatePoweredOff
import platform.CoreBluetooth.CBManagerStateUnauthorized
import platform.CoreBluetooth.CBManagerStateUnsupported
import platform.CoreLocation.CLLocationManager
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject

class IosClock : Clock {
    override fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    override fun minuteOfDay(epochMs: Long): Int {
        val offsetS = NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
        return (((epochMs / 1000 + offsetS) / 60) % 1440).toInt()
    }
}

/**
 * Base SQLCipher sur iOS : la phrase secrète (64 caractères hexadécimaux aléatoires) est fournie par la Keychain côté Swift.
 * SQLCipher est lié par le projet Xcode (paquet SPM « SQLCipher »), d'où linkSqlite = false.
 */
@OptIn(ExperimentalForeignApi::class)
object IosDatabaseFactory {
    fun driver(hexKey: String) =
        NativeSqliteDriver(
            schema = SignalDatabase.Schema,
            name = "signaltrack.db",
            onConfiguration = { config: DatabaseConfiguration ->
                config.copy(
                    extendedConfig = config.extendedConfig.copy(foreignKeyConstraints = false),
                    encryptionConfig = DatabaseConfiguration.Encryption(key = hexKey),
                )
            },
        )
}

private class CentralDelegate :
    NSObject(),
    CBCentralManagerDelegateProtocol {
    override fun centralManagerDidUpdateState(central: CBCentralManager) = Unit
}

private val centralDelegate = CentralDelegate()

// Créé seulement une fois l'autorisation accordée, pour ne pas ouvrir la demande système au lancement.
private val central by lazy { CBCentralManager(delegate = centralDelegate, queue = null) }

/** État Bluetooth ; tant que l'autorisation n'a pas été demandée, la radio est supposée active. */
fun iosRadioState(): RadioState =
    when (CBManager.authorization) {
        CBManagerAuthorizationNotDetermined -> {
            RadioState.ON
        }

        CBManagerAuthorizationAllowedAlways -> {
            when (central.state) {
                CBManagerStatePoweredOff -> RadioState.OFF
                CBManagerStateUnauthorized -> RadioState.UNAUTHORIZED
                CBManagerStateUnsupported -> RadioState.UNSUPPORTED
                else -> RadioState.ON
            }
        }

        else -> {
            RadioState.UNAUTHORIZED
        }
    }

/** Dernière position connue du système ; l'autorisation est celle déjà demandée pour le Wi-Fi. */
class IosLocationProvider : LocationProvider {
    private val manager = CLLocationManager()

    @OptIn(ExperimentalForeignApi::class)
    override suspend fun current(): GeoPoint? =
        withContext(Dispatchers.Main) {
            manager.location?.coordinate?.useContents { GeoPoint(latitude, longitude) }
        }

    override fun mapUrl(point: GeoPoint): String = "https://maps.apple.com/?q=${point.latitude},${point.longitude}"
}
