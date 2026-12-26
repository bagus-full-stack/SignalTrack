package dev.assami.signaltrack.core.model

/*
 * Types de base partagés par toute l'application.
 * Les horodatages sont en millisecondes depuis l'epoch Unix, en UTC.
 */

/** Plateforme d'exécution, pour adapter les fonctions disponibles. */
enum class Platform { ANDROID, IOS }

/** Une annonce BLE reçue lors d'un scan. */
data class Advertisement(
    /** Adresse MAC (Android) ou UUID système (iOS). Ne quitte jamais le téléphone. */
    val platformId: String,
    val name: String?,
    val rssi: Int,
    val timestampMs: Long,
    val txPower: Int? = null,
    val serviceUuids: List<String> = emptyList(),
    /** Identifiant fabricant (company identifier) s'il est annoncé. */
    val manufacturerId: Int? = null,
    /** Octets du fabricant en hexadécimal, sans l'identifiant. */
    val manufacturerData: String? = null,
    /** Données de service, clé = UUID de service, valeur = octets en hexadécimal. */
    val serviceData: Map<String, String> = emptyMap(),
    val connectable: Boolean = true,
)

/** Appareil BLE suivi par l'utilisateur. */
data class TrackedDevice(
    /** UUID interne, identique sur tous les téléphones du compte. */
    val id: String,
    val platformId: String,
    val detectedName: String?,
    val customName: String?,
    val fingerprintHash: String?,
    val firstSeenMs: Long,
    val lastSeenMs: Long?,
    val modifiedMs: Long,
    val deletedMs: Long? = null,
) {
    val label: String get() = customName?.takeIf { it.isNotBlank() } ?: detectedName ?: "Appareil sans nom"
}

/** Mesure de RSSI conservée localement. */
data class Measurement(
    val deviceId: String,
    val timestampMs: Long,
    val rssiRaw: Int,
    val rssiSmoothed: Double,
)

/** Niveau de proximité affiché à la place d'une distance en mètres. */
enum class ProximityLevel(
    val order: Int,
) {
    VERY_CLOSE(0),
    CLOSE(1),
    FAR(2),
    OUT_OF_RANGE(3),
}

/** Bande Wi-Fi. */
enum class WifiBand { GHZ_2_4, GHZ_5, GHZ_6, UNKNOWN }

/** Réseau Wi-Fi vu lors d'un scan (Android) ou réseau connecté. */
data class WifiNetwork(
    val ssid: String?,
    val bssid: String?,
    /** Null sur iOS : aucune API publique ne fournit le RSSI Wi-Fi. */
    val rssi: Int?,
    val frequencyMhz: Int?,
    val linkSpeedMbps: Int? = null,
    val security: String? = null,
    val channelWidthMhz: Int? = null,
) {
    val band: WifiBand get() = frequencyMhz?.let { bandOf(it) } ?: WifiBand.UNKNOWN
    val channel: Int? get() = frequencyMhz?.let { channelOf(it) }

    companion object {
        fun bandOf(freq: Int): WifiBand =
            when (freq) {
                in 2400..2500 -> WifiBand.GHZ_2_4
                in 5150..5895 -> WifiBand.GHZ_5
                in 5925..7125 -> WifiBand.GHZ_6
                else -> WifiBand.UNKNOWN
            }

        fun channelOf(freq: Int): Int? =
            when {
                freq == 2484 -> 14
                freq in 2412..2472 -> (freq - 2407) / 5
                freq in 5150..5895 -> (freq - 5000) / 5
                freq in 5955..7115 -> (freq - 5950) / 5
                else -> null
            }
    }
}

/** Ce que la plateforme permet réellement (cahier des charges, section 3). */
data class PlatformCapabilities(
    val platform: Platform,
    val bleScan: Boolean = true,
    val wifiConnectedRssi: Boolean,
    val wifiScan: Boolean,
    val continuousBackgroundBle: Boolean,
    val homeWidgets: Boolean = true,
) {
    companion object {
        val ANDROID =
            PlatformCapabilities(
                platform = Platform.ANDROID,
                wifiConnectedRssi = true,
                wifiScan = true,
                continuousBackgroundBle = true,
            )
        val IOS =
            PlatformCapabilities(
                platform = Platform.IOS,
                wifiConnectedRssi = false,
                wifiScan = false,
                continuousBackgroundBle = false,
            )

        fun of(platform: Platform) = if (platform == Platform.ANDROID) ANDROID else IOS
    }
}
