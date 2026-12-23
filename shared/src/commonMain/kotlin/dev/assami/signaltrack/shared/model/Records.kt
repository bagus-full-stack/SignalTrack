package dev.assami.signaltrack.shared.model

import dev.assami.signaltrack.core.alerts.QuietHours
import dev.assami.signaltrack.core.line.QualityThresholds
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.signal.FilterKind
import dev.assami.signaltrack.core.sync.Syncable

/**
 * Enregistrements locaux. Les champs marqués « local » ne quittent jamais le téléphone
 * (adresse BLE, mesures brutes) — cahier des charges, section 9.
 */

data class AppDeviceRecord(
    override val id: String,
    val platform: Platform,
    val role: DeviceRole,
    val name: String,
    val room: String?,
    val roomOffsetDb: Double = 0.0,
    val lastHeartbeatMs: Long? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val appVersion: String? = null,
    override val modifiedMs: Long,
    override val deletedMs: Long? = null,
) : Syncable

data class TrackedDeviceRecord(
    override val id: String,
    /** Local : adresse MAC (Android) ou UUID CoreBluetooth (iOS). */
    val platformId: String?,
    val displayName: String,
    val detectedName: String?,
    val fingerprintHash: String?,
    val rssiAtOneMeter: Int?,
    val firstSeenMs: Long,
    /** Local : dernière détection par ce téléphone. */
    val lastSeenMs: Long?,
    val lastRssi: Int? = null,
    override val modifiedMs: Long,
    override val deletedMs: Long? = null,
) : Syncable

enum class AlertType(
    val api: String,
) {
    THRESHOLD("threshold"),
    LOSS("loss"),
}

data class AlertRuleRecord(
    override val id: String,
    val deviceId: String,
    val type: AlertType,
    val thresholdDbm: Int?,
    val lossDelaySeconds: Int?,
    val enabled: Boolean,
    override val modifiedMs: Long,
    override val deletedMs: Long? = null,
) : Syncable

enum class JournalType(
    val api: String,
) {
    LOST("lost"),
    RECOVERED("recovered"),
    THRESHOLD_CROSSED("threshold_crossed"),
    SENTINEL_OFFLINE("sentinel_offline"),
    WIFI_CHANGED("wifi_changed"),
    LOW_BATTERY("low_battery"),
    LINE_OUTAGE("line_outage"),
    LINE_RESTORED("line_restored"),
    UNKNOWN_DEVICE("unknown_device"),
    ;

    companion object {
        fun fromApi(v: String) = entries.firstOrNull { it.api == v }
    }
}

data class JournalRecord(
    override val id: String,
    val deviceId: String?,
    val type: JournalType,
    val occurredMs: Long,
    val detail: Map<String, String> = emptyMap(),
    override val modifiedMs: Long,
    override val deletedMs: Long? = null,
) : Syncable

data class SessionNoteRecord(
    override val id: String,
    val deviceId: String,
    val startedMs: Long,
    val endedMs: Long?,
    val note: String,
    override val modifiedMs: Long,
    override val deletedMs: Long? = null,
) : Syncable

data class LineEpisodeRecord(
    override val id: String,
    val appDeviceId: String,
    val kind: String,
    val cause: String?,
    val startedMs: Long,
    val endedMs: Long?,
    override val modifiedMs: Long,
    override val deletedMs: Long? = null,
) : Syncable

data class LineProbeRecord(
    val id: String,
    val appDeviceId: String,
    val probedMs: Long,
    val medianMs: Double?,
    val lossPct: Double,
    val jitterMs: Double?,
    val networkType: String,
    val rssi: Int?,
    val controlReachable: Boolean?,
    val uploaded: Boolean = false,
    val channel: Int? = null,
)

data class MinuteRecord(
    val deviceId: String,
    val minuteStartMs: Long,
    val rssiAvg: Double,
    val rssiMin: Int,
    val rssiMax: Int,
    val samples: Int,
    val uploaded: Boolean = false,
)

data class SightingRecord(
    val deviceId: String,
    val sentinelId: String,
    val seenMs: Long,
    val rssiSmoothed: Double?,
    val proximity: Int?,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Réglages synchronisés (table user_setting, colonne data). */
data class UserSettings(
    val filterKind: FilterKind = FilterKind.MOVING_AVERAGE,
    val filterWindow: Int = 8,
    val rssiAtOneMeter: Int = -59,
    val lossDelaySeconds: Int = 60,
    val quietHours: QuietHours? = null,
    val discreetNotifications: Boolean = false,
    val retentionDays: Int = 30,
    val unknownDeviceAlerts: Boolean = false,
    val lineMonitoring: Boolean = false,
    val lineIntervalMinutes: Int = 15,
    val lineTarget: String? = null,
    // Sondes par diagnostic (F-NET-02).
    val lineProbes: Int = 20,
    // F-MON-07 : pas de test sur réseau mobile sans accord explicite.
    val lineOnCellular: Boolean = false,
    val lineDegradedLossPct: Int = 5,
    val lineLatencyFactor: Int = 3,
    // Seuils de la qualité de connexion (F-NET-03).
    // Écart minimal entre deux sentinelles pour annoncer une pièce (F-ROM-03).
    val roomMarginDb: Int = 6,
    val qualityGoodLatencyMs: Int = 60,
    val qualityPoorLatencyMs: Int = 200,
    val qualityGoodLossPct: Int = 1,
    val qualityPoorLossPct: Int = 5,
    val qualityGoodRssi: Int = -65,
    val qualityPoorRssi: Int = -80,
    val heartbeatMinutes: Int = 5,
    val outOfRangeSeconds: Int = 30,
    val lowBatteryPercent: Int = 20,
    val veryCloseOffset: Int = 6,
    val closeOffset: Int = 10,
    val trackerMinutes: Int = 30,
    val trackerContexts: Int = 3,
    // Cible de contrôle choisie (F-MON-08), null : DNS public par défaut.
    val lineControlTarget: String? = null,
    // Durée d'une coupure avant alerte (F-MON-06).
    val lineOutageAlertMinutes: Int = 5,
    // Relance d'une alerte sans accusé après ce délai, 0 : jamais (F-SEN-10).
    val ackRelaunchMinutes: Int = 0,
    // Plage sans surveillance par les sentinelles, heures locales (F-SEN-09).
    val suspendFromHour: Int? = null,
    val suspendToHour: Int? = null,
    val signalInPercent: Boolean = false,
    // Mode économe : scan 5 s sur 15 (NF-04).
    val economyScan: Boolean = false,
    val defaultThresholdDbm: Int = -80,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val language: String? = null,
    val emailFallback: Boolean = true,
    // Sel partagé par les téléphones du compte pour l'empreinte des appareils (jamais l'adresse BLE).
    val fingerprintSalt: String? = null,
    val modifiedMs: Long = 0,
)

fun UserSettings.qualityThresholds() =
    QualityThresholds(
        qualityGoodLatencyMs.toDouble(),
        qualityPoorLatencyMs.toDouble(),
        qualityGoodLossPct.toDouble(),
        qualityPoorLossPct.toDouble(),
        qualityGoodRssi,
        qualityPoorRssi,
    )
