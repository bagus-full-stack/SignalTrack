package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.rooms.Confidence
import dev.assami.signaltrack.core.rooms.MultiSentinelLoss
import dev.assami.signaltrack.core.rooms.RoomEstimate
import dev.assami.signaltrack.core.rooms.RoomEstimator
import dev.assami.signaltrack.core.rooms.SentinelReading
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.SightingRecord
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord

/** Pièce probable et dernière détection pour un appareil suivi (sections 5.13 et 5.15). */
data class DeviceWhereabouts(
    val device: TrackedDeviceRecord,
    val estimate: RoomEstimate,
    /** Dernière détection, tous téléphones confondus : nom de la sentinelle ou « ce téléphone ». */
    val lastSeenBy: String?,
    val lastSeenRoom: String?,
    val lastSeenMs: Long?,
)

class RoomService(private val estimator: RoomEstimator = RoomEstimator()) {

    fun whereabouts(
        devices: List<TrackedDeviceRecord>,
        sightings: List<SightingRecord>,
        phones: List<AppDeviceRecord>,
        thisPhoneId: String?,
        nowMs: Long,
    ): List<DeviceWhereabouts> {
        val sentinels = phones.filter { it.role == DeviceRole.SENTINEL }.associateBy { it.id }
        val phonesById = phones.associateBy { it.id }
        return devices.map { d ->
            val mine = sightings.filter { it.deviceId == d.id }
            val readings = mine.mapNotNull { s ->
                val sentinel = sentinels[s.sentinelId] ?: return@mapNotNull null
                val room = sentinel.room ?: return@mapNotNull null
                SentinelReading(s.sentinelId, room, s.rssiSmoothed ?: return@mapNotNull null, s.seenMs)
            }
            val estimate = if (readings.isEmpty()) RoomEstimate(null, Confidence.LOW, null, 0) else estimator.estimate(readings, nowMs)
            val last = MultiSentinelLoss.lastSeen(mine.associate { it.sentinelId to it.seenMs })
            val local = d.lastSeenMs
            val (by, room, at) = when {
                local != null && (last == null || local >= last.second) -> Triple(t(SharedStrings.thisPhone), null, local)
                last != null -> {
                    val p = phonesById[last.first]
                    Triple(p?.name ?: "Une sentinelle", p?.room, last.second)
                }
                else -> Triple(null, null, null)
            }
            DeviceWhereabouts(d, estimate, by, room, at).let { w -> if (thisPhoneId != null && last?.first == thisPhoneId) w.copy(lastSeenBy = t(SharedStrings.thisPhone)) else w }
        }
    }

    /** « Je suis dans cette pièce » : ajuste les décalages des sentinelles (F-ROM-03). */
    fun calibrate(sightings: List<SightingRecord>, phones: List<AppDeviceRecord>, actualRoom: String, nowMs: Long): Map<String, Double> {
        val sentinels = phones.filter { it.role == DeviceRole.SENTINEL && it.room != null }.associateBy { it.id }
        val readings = sightings.mapNotNull { s ->
            val p = sentinels[s.sentinelId] ?: return@mapNotNull null
            SentinelReading(s.sentinelId, p.room!!, s.rssiSmoothed ?: return@mapNotNull null, s.seenMs)
        }
        estimator.calibrate(readings, actualRoom, nowMs)
        return estimator.offsets()
    }
}
