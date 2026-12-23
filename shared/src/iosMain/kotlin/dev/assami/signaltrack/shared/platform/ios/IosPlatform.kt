package dev.assami.signaltrack.shared.platform.ios

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.cash.sqldelight.driver.native.wrapConnection
import co.touchlab.sqliter.DatabaseConfiguration
import dev.assami.signaltrack.db.SignalDatabase
import dev.assami.signaltrack.shared.platform.Clock
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSince1970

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
