package dev.assami.signaltrack.core.sentinel

import dev.assami.signaltrack.core.CoreStrings
import dev.assami.signaltrack.core.L10n.t

/** Rôle d'un téléphone du compte (F-SEN-01). */
enum class DeviceRole { SENTINEL, RECEIVER }

/** Règles de santé d'une sentinelle (F-SEN-05, F-SEN-08). */
data class SentinelHealthConfig(
    val heartbeatIntervalMs: Long = 5 * 60_000L,
    val offlineAfterMs: Long = 15 * 60_000L,
    val lowBatteryPercent: Int = 20,
) {
    init {
        require(offlineAfterMs > heartbeatIntervalMs) { "Le délai hors ligne doit dépasser l'intervalle du heartbeat" }
    }
}

enum class SentinelStatus { ONLINE, OFFLINE, NEVER_SEEN }

object SentinelHealth {
    fun status(
        lastHeartbeatMs: Long?,
        nowMs: Long,
        config: SentinelHealthConfig = SentinelHealthConfig(),
    ): SentinelStatus =
        when {
            lastHeartbeatMs == null -> SentinelStatus.NEVER_SEEN
            nowMs - lastHeartbeatMs >= config.offlineAfterMs -> SentinelStatus.OFFLINE
            else -> SentinelStatus.ONLINE
        }

    fun heartbeatDue(
        lastSentMs: Long?,
        nowMs: Long,
        config: SentinelHealthConfig = SentinelHealthConfig(),
    ): Boolean = lastSentMs == null || nowMs - lastSentMs >= config.heartbeatIntervalMs
}

/** Conditions du mode sentinelle sur iOS (F-SEN-07). */
data class IosSentinelConditions(
    val appInForeground: Boolean,
    val charging: Boolean,
    val screenKeptOn: Boolean,
    val bluetoothOn: Boolean,
) {
    val allMet: Boolean get() = appInForeground && charging && screenKeptOn && bluetoothOn

    fun missing(): List<String> =
        buildList {
            if (!bluetoothOn) add(t(CoreStrings.turnOnBluetooth))
            if (!charging) add(t(CoreStrings.plugInThePhone))
            if (!appInForeground) add(t(CoreStrings.keepTheAppOpen))
            if (!screenKeptOn) add(t(CoreStrings.keepTheScreenOn))
        }
}

/**
 * Alerte de batterie faible, une seule par épisode (F-SEN-08, F-BAT-02) :
 * l'épisode se termine quand la batterie remonte de 5 points au-dessus du seuil ou se recharge.
 */
class LowBatteryEpisode(
    private val thresholdPercent: Int = 20,
) {
    private var alerted = false

    fun update(
        percent: Int,
        charging: Boolean,
    ): Boolean {
        if (charging || percent >= thresholdPercent + 5) {
            alerted = false
            return false
        }
        if (percent < thresholdPercent && !alerted) {
            alerted = true
            return true
        }
        return false
    }
}

/** Niveau de batterie BLE (Battery Service 0x180F, caractéristique 0x2A19). */
object BleBattery {
    const val SERVICE_UUID = "0000180f-0000-1000-8000-00805f9b34fb"
    const val LEVEL_CHARACTERISTIC_UUID = "00002a19-0000-1000-8000-00805f9b34fb"

    /** Décode l'octet du niveau ; null si la valeur est invalide. */
    fun parse(bytes: ByteArray): Int? {
        if (bytes.isEmpty()) return null
        val value = bytes[0].toInt() and 0xff
        return value.takeIf { it in 0..100 }
    }
}

/** Plage [from, to[ en heures, qui peut passer minuit (F-SEN-09). Vide si les bornes sont égales. */
fun isWithinHours(
    hour: Int,
    from: Int,
    to: Int,
): Boolean = if (from <= to) hour in from until to else hour >= from || hour < to
