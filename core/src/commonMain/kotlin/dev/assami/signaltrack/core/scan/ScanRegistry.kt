package dev.assami.signaltrack.core.scan

import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.signal.FilterSettings
import dev.assami.signaltrack.core.signal.ProximityClassifier
import dev.assami.signaltrack.core.signal.ProximityThresholds
import dev.assami.signaltrack.core.signal.RssiFilter

/** Une ligne de la liste « Appareils » (F-BLE-01). */
data class ScannedDevice(
    val platformId: String,
    val name: String?,
    val rssi: Int,
    val smoothedRssi: Double,
    val proximity: ProximityLevel,
    val lastSeenMs: Long,
    val firstSeenMs: Long,
    val serviceUuids: List<String>,
    val manufacturerId: Int?,
    val inRange: Boolean,
)

enum class SortOrder { SIGNAL, NAME, RECENT }

/** Filtres cumulables (F-BLE-02). */
data class DeviceFilter(
    val nameQuery: String = "",
    val minRssi: Int? = null,
    val serviceUuid: String? = null,
    val hideUnnamed: Boolean = false,
    val onlyInRange: Boolean = false,
) {
    @Suppress("ReturnCount")
    fun matches(d: ScannedDevice): Boolean {
        if (nameQuery.isNotBlank() && d.name?.contains(nameQuery.trim(), ignoreCase = true) != true) return false
        if (minRssi != null && d.smoothedRssi < minRssi) return false
        if (serviceUuid != null && d.serviceUuids.none { it.equals(serviceUuid, ignoreCase = true) }) return false
        if (hideUnnamed && d.name.isNullOrBlank()) return false
        if (onlyInRange && !d.inRange) return false
        return true
    }
}

/**
 * Registre des appareils vus pendant le scan : lissage par appareil, proximité,
 * passage « hors de portée » après [outOfRangeAfterMs] sans annonce (30 s par défaut).
 */
class ScanRegistry(
    private val filterSettings: FilterSettings = FilterSettings(),
    private val outOfRangeAfterMs: Long = 30_000,
    private val forgetAfterMs: Long = 10 * 60_000L,
    private val thresholds: (String) -> ProximityThresholds = { ProximityThresholds() },
) {
    private class Entry(
        var device: ScannedDevice,
        val filter: RssiFilter,
        val classifier: ProximityClassifier,
    )

    private val entries = LinkedHashMap<String, Entry>()

    fun onAdvertisement(ad: Advertisement): ScannedDevice {
        val entry =
            entries.getOrPut(ad.platformId) {
                Entry(
                    device =
                        ScannedDevice(
                            ad.platformId,
                            ad.name,
                            ad.rssi,
                            ad.rssi.toDouble(),
                            ProximityLevel.FAR,
                            ad.timestampMs,
                            ad.timestampMs,
                            ad.serviceUuids,
                            ad.manufacturerId,
                            true,
                        ),
                    filter = filterSettings.create(),
                    classifier = ProximityClassifier(thresholds(ad.platformId)),
                )
            }
        if (!entry.device.inRange) entry.filter.reset()
        val smoothed = entry.filter.update(ad.rssi)
        entry.classifier.thresholds = thresholds(ad.platformId)
        entry.device =
            entry.device.copy(
                name = ad.name ?: entry.device.name,
                rssi = ad.rssi,
                smoothedRssi = smoothed,
                proximity = entry.classifier.classify(smoothed),
                lastSeenMs = ad.timestampMs,
                serviceUuids = (entry.device.serviceUuids + ad.serviceUuids).distinct(),
                manufacturerId = ad.manufacturerId ?: entry.device.manufacturerId,
                inRange = true,
            )
        return entry.device
    }

    /** Met à jour les états « hors de portée » et oublie les appareils trop anciens. */
    fun onTick(nowMs: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next().value
            val silence = nowMs - e.device.lastSeenMs
            if (silence >= forgetAfterMs) {
                iterator.remove()
                continue
            }
            if (e.device.inRange && silence >= outOfRangeAfterMs) {
                e.device = e.device.copy(inRange = false, proximity = e.classifier.classify(null, present = false))
            }
        }
    }

    fun get(platformId: String): ScannedDevice? = entries[platformId]?.device

    fun list(
        filter: DeviceFilter = DeviceFilter(),
        order: SortOrder = SortOrder.SIGNAL,
    ): List<ScannedDevice> {
        val all = entries.values.map { it.device }.filter(filter::matches)
        return when (order) {
            SortOrder.SIGNAL -> all.sortedWith(compareByDescending<ScannedDevice> { it.inRange }.thenByDescending { it.smoothedRssi })
            SortOrder.NAME -> all.sortedWith(compareBy(nullsLast()) { it.name?.lowercase() })
            SortOrder.RECENT -> all.sortedByDescending { it.lastSeenMs }
        }
    }

    fun clear() = entries.clear()
}

/** Durée de vie d'un lien de partage (F-SHR-02). */
enum class ShareTtl(
    val apiValue: String,
    val ms: Long,
) {
    ONE_HOUR("1h", 3_600_000L),
    ONE_DAY("24h", 86_400_000L),
    SEVEN_DAYS("7d", 7 * 86_400_000L),
    THIRTY_DAYS("30d", 30 * 86_400_000L),
    ;

    companion object {
        val DEFAULT = SEVEN_DAYS
    }
}

/** Politique de rétention locale (F-DAT-04). */
data class RetentionPolicy(
    val days: Int = 30,
) {
    init {
        require(days in 1..365) { "La rétention doit être comprise entre 1 et 365 jours" }
    }

    fun cutoffMs(nowMs: Long): Long = nowMs - days * 86_400_000L
}
