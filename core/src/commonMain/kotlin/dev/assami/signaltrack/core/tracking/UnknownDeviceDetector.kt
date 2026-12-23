package dev.assami.signaltrack.core.tracking

/**
 * Alerte d'appareil inconnu (section 5.13).
 *
 * Signale un appareil BLE inconnu qui reste à proximité au fil des déplacements.
 * Aucune position n'est enregistrée : un « changement de contexte » est détecté par
 * le renouvellement de l'environnement (réseau Wi-Fi différent ou ensemble d'appareils
 * voisins largement renouvelé). Traitement strictement local (F-TRK-04).
 */
enum class ObservationStatus { UNKNOWN, KNOWN, IGNORED }

data class Observation(
    val fingerprint: String,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val contextChanges: Int,
    val status: ObservationStatus = ObservationStatus.UNKNOWN,
    val alertedAtMs: Long? = null,
    /** Contexte lors de la dernière observation, pour compter les changements. */
    val lastContextId: Long = 0,
)

data class TrackerConfig(
    val minFollowMs: Long = 30 * 60_000L,
    val minContextChanges: Int = 3,
    /** Au-delà de ce silence, la présence recommence à zéro. */
    val resetAfterMs: Long = 15 * 60_000L,
    val retentionMs: Long = 7 * 24 * 3_600_000L,
    /** Part de voisins renouvelés qui définit un nouveau contexte. */
    val turnoverRatio: Double = 0.6,
)

/** Suit le contexte courant à partir des empreintes visibles et du réseau Wi-Fi. */
class ContextTracker(
    private val turnoverRatio: Double = 0.6,
) {
    var contextId: Long = 0
        private set
    private var reference: Set<String> = emptySet()
    private var wifi: String? = null

    /** Met à jour le contexte ; renvoie vrai si un nouveau contexte commence. */
    fun update(
        visible: Set<String>,
        wifiBssid: String?,
    ): Boolean {
        val wifiChanged = wifiBssid != null && wifi != null && wifiBssid != wifi
        val turnover =
            if (reference.isEmpty()) {
                0.0
            } else {
                (reference - visible).size.toDouble() / reference.size
            }
        val changed = wifiChanged || (reference.size >= 3 && turnover >= turnoverRatio)
        if (changed || reference.isEmpty()) {
            if (changed) contextId++
            reference = visible
        }
        if (wifiBssid != null) wifi = wifiBssid
        return changed
    }
}

class UnknownDeviceDetector(
    var config: TrackerConfig = TrackerConfig(),
) {
    private val observations = HashMap<String, Observation>()

    fun all(): List<Observation> = observations.values.sortedByDescending { it.lastSeenMs }

    fun restore(items: List<Observation>) {
        observations.clear()
        items.forEach { observations[it.fingerprint] = it }
    }

    fun setStatus(
        fingerprint: String,
        status: ObservationStatus,
    ) {
        observations[fingerprint]?.let { observations[fingerprint] = it.copy(status = status) }
    }

    /**
     * Enregistre les empreintes visibles ; [knownFingerprints] sont les appareils
     * de l'utilisateur (suivis ou marqués connus). Renvoie les nouvelles alertes.
     */
    fun observe(
        visible: Set<String>,
        contextId: Long,
        nowMs: Long,
        knownFingerprints: Set<String>,
    ): List<Observation> {
        val alerts = mutableListOf<Observation>()
        for (fp in visible) {
            if (fp in knownFingerprints) continue
            val prev = observations[fp]
            val next =
                when {
                    prev == null || nowMs - prev.lastSeenMs > config.resetAfterMs -> {
                        Observation(
                            fingerprint = fp,
                            firstSeenMs = nowMs,
                            lastSeenMs = nowMs,
                            contextChanges = 0,
                            status = prev?.status ?: ObservationStatus.UNKNOWN,
                            alertedAtMs = prev?.alertedAtMs,
                            lastContextId = contextId,
                        )
                    }

                    else -> {
                        prev.copy(
                            lastSeenMs = nowMs,
                            contextChanges = prev.contextChanges + if (contextId != prev.lastContextId) 1 else 0,
                            lastContextId = contextId,
                        )
                    }
                }
            val following =
                next.lastSeenMs - next.firstSeenMs >= config.minFollowMs &&
                    next.contextChanges >= config.minContextChanges
            val alreadyAlerted = next.alertedAtMs != null && next.alertedAtMs >= next.firstSeenMs
            observations[fp] =
                if (following && next.status == ObservationStatus.UNKNOWN && !alreadyAlerted) {
                    next.copy(alertedAtMs = nowMs).also { alerts += it }
                } else {
                    next
                }
        }
        return alerts
    }

    /** Purge des observations de plus de 7 jours (F-TRK-04). */
    fun purge(nowMs: Long): Int {
        val expired =
            observations.values.filter {
                nowMs - it.lastSeenMs > config.retentionMs && it.status == ObservationStatus.UNKNOWN
            }
        expired.forEach { observations.remove(it.fingerprint) }
        return expired.size
    }
}
