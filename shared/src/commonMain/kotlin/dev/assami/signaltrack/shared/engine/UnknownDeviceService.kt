package dev.assami.signaltrack.shared.engine

import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.core.identity.Fingerprint
import dev.assami.signaltrack.core.model.Advertisement
import dev.assami.signaltrack.core.tracking.ContextTracker
import dev.assami.signaltrack.core.tracking.Observation
import dev.assami.signaltrack.core.tracking.ObservationStatus
import dev.assami.signaltrack.core.tracking.TrackerConfig
import dev.assami.signaltrack.core.tracking.UnknownDeviceDetector
import dev.assami.signaltrack.shared.SharedStrings
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.WifiProvider
import dev.assami.signaltrack.shared.store.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SuspiciousDevice(
    val observation: Observation,
    val name: String?,
    val lastRssi: Int?,
    val platformId: String?,
)

/**
 * Alerte d'appareil inconnu qui vous suit (section 5.12). Tout reste sur le téléphone :
 * empreintes salées propres au téléphone, purge après 7 jours, rien n'est synchronisé.
 */
class UnknownDeviceService(
    private val repo: Repository,
    private val clock: Clock,
    private val notifier: Notifier,
    private val wifi: WifiProvider,
    private val deviceSalt: () -> String,
    config: TrackerConfig = TrackerConfig(),
) : AdvertisementListener {
    private val mutex = Mutex()
    private val detector = UnknownDeviceDetector(config)
    private val context = ContextTracker(config.turnoverRatio)
    private val window = HashMap<String, Advertisement>()
    private var restored = false
    private val _alerts = MutableStateFlow<List<SuspiciousDevice>>(emptyList())
    val alerts: StateFlow<List<SuspiciousDevice>> = _alerts.asStateFlow()
    private val lastAd = HashMap<String, Advertisement>()

    private var enabled = false
    private var trackedPlatformIds = emptySet<String>()

    override suspend fun onAdvertisement(ad: Advertisement) {
        if (!enabled || ad.platformId in trackedPlatformIds) return
        mutex.withLock { window[Fingerprint.localObservation(ad, deviceSalt())] = ad }
    }

    /** Appelé chaque minute : nouveau contexte ? appareils qui suivent ? */
    suspend fun evaluate() {
        val settings = repo.store.settings()
        enabled = settings.unknownDeviceAlerts
        detector.config = detector.config.copy(minFollowMs = settings.trackerMinutes * 60_000L, minContextChanges = settings.trackerContexts)
        trackedPlatformIds =
            repo.store
                .trackedDevices()
                .mapNotNull { it.platformId }
                .toSet()
        if (!enabled) return
        val now = clock.nowMs()
        val visible: Map<String, Advertisement>
        mutex.withLock {
            if (!restored) {
                detector.restore(repo.store.observations())
                restored = true
            }
            visible = window.toMap()
            window.clear()
        }
        val bssid = runCatching { wifi.connected()?.bssid }.getOrNull()
        // Les appareils suivis sont exclus dès la réception ; les appareils marqués connus via leur statut.
        val known = emptySet<String>()
        val newAlerts =
            mutex.withLock {
                context.update(visible.keys, bssid)
                lastAd.putAll(visible)
                detector.observe(visible.keys, context.contextId, now, known).also { detector.purge(now) }
            }
        for (o in newAlerts) {
            val ad = lastAd[o.fingerprint]
            repo.log(JournalType.UNKNOWN_DEVICE, null, now, mapOf("minutes" to ((o.lastSeenMs - o.firstSeenMs) / 60_000).toString()))
            notifier.show(
                AlertNotification(
                    NotificationKind.UNKNOWN_DEVICE,
                    null,
                    t(SharedStrings.unknownDeviceNearby),
                    t(SharedStrings.anUnknownBluetoothDeviceSeems((o.lastSeenMs - o.firstSeenMs) / 60_000)),
                    now,
                    actionKey = o.fingerprint,
                ),
            )
            if (ad != null) lastAd[o.fingerprint] = ad
        }
        persist()
    }

    /** Appareils marqués connus ou ignorés (F-TRK-03). */
    private val _listed = MutableStateFlow<List<Observation>>(emptyList())
    val listed: StateFlow<List<Observation>> = _listed.asStateFlow()

    /** Recharge les listes depuis le stockage, sans attendre la prochaine évaluation. */
    suspend fun load() {
        mutex.withLock {
            if (!restored) {
                detector.restore(repo.store.observations())
                restored = true
            }
        }
        persist()
    }

    suspend fun forget(fingerprint: String) = setStatus(fingerprint, ObservationStatus.UNKNOWN)

    suspend fun markKnown(fingerprint: String) = setStatus(fingerprint, ObservationStatus.KNOWN)

    suspend fun ignore(fingerprint: String) = setStatus(fingerprint, ObservationStatus.IGNORED)

    private suspend fun setStatus(
        fp: String,
        status: ObservationStatus,
    ) {
        // Action venue d'une notification : le détecteur n'est peut-être pas encore restauré.
        mutex.withLock {
            if (!restored) {
                detector.restore(repo.store.observations())
                restored = true
            }
        }
        mutex.withLock { detector.setStatus(fp, status) }
        persist()
    }

    private suspend fun persist() {
        val all = mutex.withLock { detector.all() }
        repo.store.saveObservations(all)
        _listed.value = all.filter { it.status != ObservationStatus.UNKNOWN }
        _alerts.value =
            all.filter { it.alertedAtMs != null && it.status == ObservationStatus.UNKNOWN }.map {
                val ad = lastAd[it.fingerprint]
                SuspiciousDevice(it, ad?.name, ad?.rssi, ad?.platformId)
            }
    }
}
