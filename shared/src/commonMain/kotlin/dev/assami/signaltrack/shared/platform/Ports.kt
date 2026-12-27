package dev.assami.signaltrack.shared.platform

import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.identity.commonVendorIds
import dev.assami.signaltrack.core.line.NetworkType
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.model.PlatformCapabilities
import dev.assami.signaltrack.core.model.WifiNetwork
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Points d'entrée vers le système (Bluetooth, Wi-Fi, réseau, notifications…).
 * Chaque plateforme fournit son implémentation ; les tests et le mode démo utilisent des doublures.
 */

interface Clock {
    fun nowMs(): Long

    /** Minute de la journée (0..1439) dans le fuseau du téléphone, pour les heures calmes. */
    fun minuteOfDay(epochMs: Long): Int
}

enum class RadioState { ON, OFF, UNAUTHORIZED, UNSUPPORTED }

class GattCharacteristic(
    val uuid: String,
    val readable: Boolean,
)

class GattService(
    val uuid: String,
    val characteristics: List<GattCharacteristic>,
)

interface BleScanner {
    val radioState: StateFlow<RadioState>

    /** Flux d'annonces tant qu'il est collecté ; l'arrêt de la collecte arrête le scan. */
    fun advertisements(): Flow<Advertisement>

    /** Fait sonner une balise (service Immediate Alert 0x1802). Faux si elle ne le propose pas. */
    suspend fun ring(platformId: String): Boolean = false

    /** Lecture du service Batterie GATT (0x180F), lecture seule, null si absent ou refusé. */
    suspend fun readBatteryLevel(platformId: String): Int?

    /** Catalogue GATT, lecture seule : connexion, découverte, déconnexion. Vide si refusé. */
    suspend fun gattServices(platformId: String): List<GattService> = emptyList()

    suspend fun gattRead(
        platformId: String,
        serviceUuid: String,
        characteristicUuid: String,
    ): ByteArray? = null
}

interface WifiProvider {
    val capabilities: PlatformCapabilities

    /** Réseau connecté. Sur iOS, le RSSI est toujours null (aucune API publique). */
    suspend fun connected(): WifiNetwork?

    /** Réseaux voisins. Liste vide sur iOS ou si le système limite les scans. */
    suspend fun scan(): List<WifiNetwork>

    /** Vrai si le système a refusé le dernier scan (F-WIF-02). */
    val scanThrottled: Boolean get() = false
}

data class ProbeTarget(
    val host: String,
    val port: Int = 443,
    val useHttp: Boolean = true,
    val path: String = "/",
) {
    companion object {
        /** Cible principale : la fonction ping du backend. Cible témoin : un DNS public. */
        val CONTROL = ProbeTarget("1.1.1.1", 443, useHttp = false)
    }
}

interface NetworkProber {
    suspend fun probe(
        target: ProbeTarget,
        count: Int,
    ): ProbeResult

    fun currentNetworkType(): NetworkType

    fun isOnline(): Boolean
}

interface Notifier {
    fun show(notification: AlertNotification)

    fun canNotify(): Boolean
}

interface DeviceInfo {
    val platform: Platform
    val appVersion: String
    val defaultDeviceName: String

    /** Code de langue du système (« fr », « en »…). */
    val language: String

    fun batteryPercent(): Int?

    /** Adresse IPv4 sur le réseau local, null si inconnue. */
    fun localIp(): String? = null

    fun isCharging(): Boolean?
}

/** Stockage clé-valeur chiffré (Keystore Android, Keychain iOS). */
interface SecureStore {
    fun get(key: String): String?

    fun put(
        key: String,
        value: String,
    )

    fun remove(key: String)
}

interface IdGenerator {
    fun uuid(): String
}

/** Partage d'un fichier par la feuille de partage du système. */
interface FileSharer {
    suspend fun share(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    )
}

/** Rendu d'un rapport PDF (Canvas Android, UIGraphicsPDFRenderer iOS). */
interface PdfRenderer {
    /** [unit] : « dBm » pour le signal, « ms » pour la latence (échelle depuis zéro). */
    suspend fun render(
        title: String,
        lines: List<String>,
        chart: List<Double>,
        unit: String,
    ): ByteArray
}

/** Rafraîchissement des widgets d'écran d'accueil. */
interface WidgetBridge {
    fun publish(snapshot: WidgetSnapshot)
}

data class WidgetSnapshot(
    val items: List<WidgetItem>,
    val updatedAtMs: Long,
)

data class WidgetItem(
    val deviceId: String,
    val label: String,
    val proximity: String,
    val rssi: Int?,
    val lastSeenMs: Long?,
)

/** Appareil vu par la recherche Bluetooth classique : un nom, mais pas de suivi possible en BLE. */
data class ClassicDevice(
    val address: String,
    val name: String,
    val paired: Boolean,
)

/** Android seulement : iOS n'expose pas la recherche classique. */
fun interface ClassicScanner {
    /** Liste cumulée ; la recherche s'arrête quand la collecte est annulée. */
    fun devices(): kotlinx.coroutines.flow.Flow<List<ClassicDevice>>
}

/** Ceux qui ne sont pas déjà dans la liste BLE, filtrés par le nom recherché. */
fun classicOnly(
    classic: List<ClassicDevice>,
    bleAddresses: Set<String>,
    query: String,
): List<ClassicDevice> = classic.filter { it.address !in bleAddresses && it.name.contains(query.trim(), ignoreCase = true) }

data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
)

interface LocationProvider {
    /** Position du téléphone, null si refusée, coupée ou indisponible. */
    suspend fun current(): GeoPoint?

    /** Adresse qui ouvre ce point dans l'application de cartes du système. */
    fun mapUrl(point: GeoPoint): String
}

/** Un critère d'un scan filtré : une annonce passe si elle répond à l'un d'eux. */
data class ScanTarget(
    val address: String? = null,
    val manufacturerId: Int? = null,
    val serviceUuid: String? = null,
)

/**
 * Filtres du scan écran éteint. L'adresse seule ne suffit pas : les adresses « aléatoires » (la plupart
 * des téléphones et balises) ne passent pas le filtre d'Android. On ajoute les fabricants courants et les
 * services des appareils suivis ; le moteur écarte ensuite tout ce qui n'est pas suivi.
 */
fun screenOffTargets(
    addresses: List<String>,
    services: List<String>,
): List<ScanTarget> =
    if (addresses.isEmpty()) {
        emptyList()
    } else {
        addresses.map { ScanTarget(address = it) } +
            commonVendorIds.map { ScanTarget(manufacturerId = it) } +
            services.distinct().map { ScanTarget(serviceUuid = it) }
    }
