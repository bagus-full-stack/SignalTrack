package dev.assami.signaltrack.shared.platform.android

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.assami.signaltrack.db.SignalDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Base SQLCipher (AES-256) ; la clé ne quitte jamais le Keystore chiffré. */
object DatabaseFactory {
    fun driver(
        context: Context,
        secure: KeystoreSecureStore,
    ): SqlDriver {
        System.loadLibrary("sqlcipher")
        return AndroidSqliteDriver(
            schema = SignalDatabase.Schema,
            context = context,
            name = "signaltrack.db",
            factory = SupportOpenHelperFactory(secure.databaseKey()),
        )
    }
}
