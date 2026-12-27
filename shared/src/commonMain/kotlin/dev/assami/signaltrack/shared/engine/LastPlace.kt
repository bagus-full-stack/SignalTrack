package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.core.presence.PresenceEvent
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.platform.GeoPoint
import dev.assami.signaltrack.shared.platform.LocationProvider
import dev.assami.signaltrack.shared.platform.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val REFRESH_MS = 60_000L
private const val IDS_KEY = "place_ids"

data class Place(
    val point: GeoPoint,
    val atMs: Long,
)

/**
 * Dernier lieu où un appareil a été entendu. Désactivé par défaut, gardé sur le téléphone
 * (stockage chiffré), jamais synchronisé : un seul point par appareil.
 */
class LastPlaceService(
    private val secure: SecureStore,
    private val location: LocationProvider?,
    private val scope: CoroutineScope,
) : PresenceListener {
    private val lastTry = HashMap<String, Long>()

    val available: Boolean get() = location != null

    fun isEnabled(deviceId: String): Boolean = deviceId in enabledIds()

    /** Vrai tant qu'un appareil demande son lieu : le suivi de fond doit alors tourner. */
    val anyEnabled: Boolean get() = enabledIds().isNotEmpty()

    fun setEnabled(
        deviceId: String,
        enabled: Boolean,
    ) {
        val ids = if (enabled) enabledIds() + deviceId else enabledIds() - deviceId
        if (ids.isEmpty()) secure.remove(IDS_KEY) else secure.put(IDS_KEY, ids.joinToString(","))
        if (!enabled) secure.remove(placeKey(deviceId))
        lastTry.remove(deviceId)
    }

    private fun enabledIds(): Set<String> =
        secure
            .get(IDS_KEY)
            ?.split(',')
            ?.toSet()
            .orEmpty()

    fun last(deviceId: String): Place? {
        val parts = secure.get(placeKey(deviceId))?.split(',').orEmpty()
        val lat = parts.getOrNull(0)?.toDoubleOrNull()
        val lon = parts.getOrNull(1)?.toDoubleOrNull()
        val at = parts.getOrNull(2)?.toLongOrNull()
        return if (lat != null && lon != null && at != null) Place(GeoPoint(lat, lon), at) else null
    }

    fun mapUrl(place: Place): String? = location?.mapUrl(place.point)

    override suspend fun onSeen(
        device: TrackedDeviceRecord,
        smoothedRssi: Double,
        proximity: ProximityLevel,
        atMs: Long,
    ) {
        if (!isEnabled(device.id) || atMs - (lastTry[device.id] ?: 0L) < REFRESH_MS) return
        lastTry[device.id] = atMs
        // Hors du fil des annonces : un point GPS peut prendre plusieurs secondes.
        scope.launch {
            val point = location?.current() ?: return@launch
            if (isEnabled(device.id)) secure.put(placeKey(device.id), "${point.latitude},${point.longitude},$atMs")
        }
    }

    override suspend fun onPresenceEvent(
        device: TrackedDeviceRecord,
        event: PresenceEvent,
    ) = Unit

    private fun placeKey(id: String) = "place_$id"
}
