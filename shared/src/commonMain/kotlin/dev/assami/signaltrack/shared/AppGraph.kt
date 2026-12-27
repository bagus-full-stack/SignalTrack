package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.alerts.AlertNotification
import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.core.model.Platform
import dev.assami.signaltrack.core.rooms.CalibrationSample
import dev.assami.signaltrack.core.rooms.SentinelReading
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.RetentionPolicy
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.wifi.HeatPoint
import dev.assami.signaltrack.shared.auth.AuthService
import dev.assami.signaltrack.shared.auth.AuthState
import dev.assami.signaltrack.shared.demo.DemoBleScanner
import dev.assami.signaltrack.shared.demo.DemoProber
import dev.assami.signaltrack.shared.demo.DemoWifiProvider
import dev.assami.signaltrack.shared.engine.ExportService
import dev.assami.signaltrack.shared.engine.LastPlaceService
import dev.assami.signaltrack.shared.engine.LineMonitorService
import dev.assami.signaltrack.shared.engine.PushHandler
import dev.assami.signaltrack.shared.engine.RoomService
import dev.assami.signaltrack.shared.engine.SentinelCoordinator
import dev.assami.signaltrack.shared.engine.TrackingEngine
import dev.assami.signaltrack.shared.engine.UnknownDeviceService
import dev.assami.signaltrack.shared.engine.WifiAssistantService
import dev.assami.signaltrack.shared.model.AlertRuleRecord
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.JournalType
import dev.assami.signaltrack.shared.platform.BleScanner
import dev.assami.signaltrack.shared.platform.ClassicScanner
import dev.assami.signaltrack.shared.platform.Clock
import dev.assami.signaltrack.shared.platform.DeviceInfo
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.IdGenerator
import dev.assami.signaltrack.shared.platform.LocationProvider
import dev.assami.signaltrack.shared.platform.NetworkProber
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.platform.ProbeTarget
import dev.assami.signaltrack.shared.platform.SecureStore
import dev.assami.signaltrack.shared.platform.WidgetBridge
import dev.assami.signaltrack.shared.platform.WidgetItem
import dev.assami.signaltrack.shared.platform.WidgetSnapshot
import dev.assami.signaltrack.shared.platform.WifiProvider
import dev.assami.signaltrack.shared.pro.AdLog
import dev.assami.signaltrack.shared.pro.LabRecorder
import dev.assami.signaltrack.shared.pro.LocalApi
import dev.assami.signaltrack.shared.remote.RemoteSync
import dev.assami.signaltrack.shared.remote.ServerApi
import dev.assami.signaltrack.shared.store.LocalStore
import dev.assami.signaltrack.shared.store.Repository
import dev.assami.signaltrack.shared.sync.SyncEngine
import dev.assami.signaltrack.shared.sync.SyncStatus
import dev.assami.signaltrack.shared.util.SemVer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Planification système (WorkManager / BGTaskScheduler, service de premier plan Android). */
interface BackgroundScheduler {
    fun schedulePeriodicSync()

    fun scheduleLineMonitor(intervalMinutes: Int)

    fun cancelLineMonitor()

    /** Service de premier plan Android (type connectedDevice) ; sans effet sur iOS. */
    fun startBackgroundTracking()

    fun stopBackgroundTracking()
}

/** Tout ce que fournit la plateforme. */
@Suppress("LongParameterList")
class PlatformServices(
    val clock: Clock,
    val ble: BleScanner,
    val wifi: WifiProvider,
    val prober: NetworkProber,
    val notifier: Notifier,
    val info: DeviceInfo,
    val secure: SecureStore,
    val ids: IdGenerator,
    val sharer: FileSharer,
    val pdf: PdfRenderer,
    val widgets: WidgetBridge,
    val scheduler: BackgroundScheduler,
    val store: LocalStore,
    /** Null quand aucun serveur n'est configuré : l'application fonctionne alors sans compte. */
    val auth: AuthService?,
    val api: ServerApi?,
    val remote: RemoteSync?,
    val pingUrlHost: String?,
    val classic: ClassicScanner? = null,
    val location: LocationProvider? = null,
)

data class AppStatus(
    val ready: Boolean = false,
    val thisDevice: AppDeviceRecord? = null,
    val demo: Boolean = false,
    val updateRequired: Boolean = false,
    val updateAvailable: String? = null,
    val onboardingDone: Boolean = false,
    /** F-SYN-01 : rien ne part vers le serveur tant que l'utilisateur n'a pas accepté. */
    val syncConsent: Boolean = false,
    /** F-SEN-01 : consentement dédié (jeton push, heartbeat, événements). */
    val sentinelConsent: Boolean = false,
)

/** Assemblage des services (injection manuelle, sans framework). */
@Suppress("TooManyFunctions")
class AppGraph(
    val platform: PlatformServices,
) {
    val clock get() = platform.clock
    val store get() = platform.store
    val auth get() = platform.auth

    val repo =
        Repository(platform.store, platform.clock, platform.ids) {
            canSync()
        }

    private val _status = MutableStateFlow(AppStatus())
    val status: StateFlow<AppStatus> = _status.asStateFlow()

    private val demoScanner by lazy { DemoBleScanner(platform.clock) }
    private val demoWifi by lazy { DemoWifiProvider(platform.wifi.capabilities) }
    private val demoProber by lazy { DemoProber() }
    private val wifiSource: WifiProvider get() = if (_status.value.demo) demoWifi else platform.wifi
    private val proberSource: NetworkProber get() = if (_status.value.demo) demoProber else platform.prober

    private val delegatingWifi =
        object : WifiProvider {
            override val capabilities get() = wifiSource.capabilities

            override suspend fun connected() = wifiSource.connected()

            override suspend fun scan() = wifiSource.scan()

            override val scanThrottled get() = wifiSource.scanThrottled
        }
    private val delegatingProber =
        object : NetworkProber {
            override suspend fun probe(
                target: ProbeTarget,
                count: Int,
            ) = proberSource.probe(target, count)

            override fun currentNetworkType() = proberSource.currentNetworkType()

            override fun isOnline() = proberSource.isOnline()
        }

    private var cachedTarget: ProbeTarget = ProbeTarget.CONTROL

    val tracking = TrackingEngine(repo, platform.clock, platform.notifier)
    val places = LastPlaceService(platform.secure, platform.location, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    /** Le lieu se relève aussi écran éteint : le suivi de fond démarre avec l'interrupteur. */
    suspend fun setRememberPlace(
        deviceId: String,
        enabled: Boolean,
    ) {
        places.setEnabled(deviceId, enabled)
        if (needsBackgroundTracking(store.alertRules())) {
            runCatching { platform.scheduler.startBackgroundTracking() }
        } else if (thisDevice().role != DeviceRole.SENTINEL) {
            platform.scheduler.stopBackgroundTracking()
        }
    }

    private fun needsBackgroundTracking(rules: List<AlertRuleRecord>) = places.anyEnabled || rules.any { it.enabled && it.deletedMs == null }

    /** Sans effet en mode démo. */
    suspend fun ring(platformId: String): Boolean = !status.value.demo && platform.ble.ring(platformId)

    val sync: SyncEngine? = platform.remote?.let { SyncEngine(platform.store, it, platform.clock) }
    val sentinel: SentinelCoordinator? =
        if (platform.api != null && platform.remote != null) {
            SentinelCoordinator(repo, platform.api, platform.remote, platform.clock, platform.info, ::canSentinel, inBackground = { send ->
                scope?.launch { send() } ?: send()
            })
        } else {
            null
        }
    val line =
        LineMonitorService(
            repo = repo,
            prober = delegatingProber,
            wifi = delegatingWifi,
            clock = platform.clock,
            ids = platform.ids,
            notifier = platform.notifier,
            appDeviceId = { thisDevice().id },
            primaryTarget = { cachedTarget },
            onLineEvent = { outage, at -> sentinel?.reportLine(outage, at) },
        )
    val unknown = UnknownDeviceService(repo, platform.clock, platform.notifier, delegatingWifi, ::deviceSalt)
    val wifi = WifiAssistantService(delegatingWifi, delegatingProber, repo, platform.clock, { cachedTarget })
    val export =
        ExportService(repo, platform.clock, platform.info, platform.ids, platform.sharer, platform.pdf, platform.api) {
            (platform.auth?.state?.value as? AuthState.SignedIn)?.account?.userId
        }
    val rooms = RoomService()
    private val gatt = Mutex()
    val push: PushHandler? = platform.api?.let { PushHandler(it, platform.notifier, platform.clock) }

    private var scope: CoroutineScope? = null
    private var loops: Job? = null

    fun isSignedIn() = platform.auth?.state?.value is AuthState.SignedIn

    fun canSync() = isSignedIn() && _status.value.syncConsent

    fun canSentinel() = canSync() && _status.value.sentinelConsent

    /** Seul point d'entrée de la synchronisation : sans consentement, aucune requête ne part. */
    suspend fun syncNow() {
        loadConsents()
        if (canSync()) sync?.syncOnce()
    }

    private suspend fun loadConsents() {
        _status.value =
            _status.value.copy(
                syncConsent = store.meta(META_SYNC_CONSENT) == "1",
                sentinelConsent = store.meta(META_SENTINEL_CONSENT) == "1",
            )
    }

    suspend fun setSyncConsent(granted: Boolean) {
        if (!granted) {
            setSentinelConsent(false)
            // Retrait : plus aucun envoi ; à la réactivation, tout est remis en file.
            store.removeOutbox(store.outbox(10_000).map { it.id })
            store.putMeta(META_LINKED, null)
        }
        store.putMeta(META_SYNC_CONSENT, if (granted) "1" else null)
        _status.value = _status.value.copy(syncConsent = granted)
        if (granted) checkVersion()
    }

    suspend fun setSentinelConsent(granted: Boolean) {
        if (!granted && thisDevice().role == DeviceRole.SENTINEL) setRole(DeviceRole.RECEIVER, thisDevice().room)
        store.putMeta(META_SENTINEL_CONSENT, if (granted) "1" else null)
        _status.value = _status.value.copy(sentinelConsent = granted)
    }

    val hasBackend get() = platform.auth != null

    suspend fun thisDevice(): AppDeviceRecord =
        _status.value.thisDevice ?: repo
            .thisDevice(platform.info.platform, platform.info.defaultDeviceName, platform.info.appVersion)
            .also { d -> _status.value = _status.value.copy(thisDevice = d) }

    private fun deviceSalt(): String = platform.secure.get(KEY_DEVICE_SALT) ?: platform.ids.uuid().also { platform.secure.put(KEY_DEVICE_SALT, it) }

    /** Démarrage : appelé une fois par l'application (Android Application.onCreate, iOS App.init). */
    fun start(scope: CoroutineScope) {
        if (this.scope != null) return
        this.scope = scope
        tracking.advertisementListeners += unknown
        tracking.advertisementListeners += adLog
        tracking.advertisementListeners += lab
        sentinel?.let { tracking.presenceListeners += it }
        tracking.presenceListeners += places
        scope.launch {
            loadConsents()
            val device = thisDevice()
            sentinel?.bind(device)
            val settings = store.settings()
            applyLanguage(settings.language)
            cachedTarget = targetFrom(settings.lineTarget)
            tracking.reload()
            restoreScanFilter()
            _status.value =
                _status.value.copy(
                    ready = true,
                    onboardingDone = store.meta(META_ONBOARDING) == "1",
                    demo = store.meta(META_DEMO) == "1",
                )
            if (_status.value.demo) startScan()
            if (settings.lineMonitoring) platform.scheduler.scheduleLineMonitor(settings.lineIntervalMinutes.coerceAtLeast(15))
            checkVersion()
        }
        // Rechargement du moteur à chaque changement des données qui le configurent.
        scope.launch {
            store.observeSettings().distinctUntilChanged().collect { s ->
                applyLanguage(s.language)
                cachedTarget = targetFrom(s.lineTarget)
                tracking.reload()
            }
        }
        scope.launch {
            store
                .observeTrackedDevices()
                .map { l -> l.map { it.id to it.modifiedMs } }
                .distinctUntilChanged()
                .collect { tracking.reload() }
        }
        // F-MON-01 : 1 ou 5 min tant que l'application ou son service est actif.
        scope.launch {
            store.observeSettings().map { it.lineMonitoring to it.lineIntervalMinutes }.distinctUntilChanged().collectLatest { (on, minutes) ->
                while (on && minutes < 15) {
                    delay(minutes * 60_000L)
                    runCatching { line.runOnce() }
                }
            }
        }
        scope.launch {
            store.observeAlertRules().distinctUntilChanged().collect { rules ->
                tracking.reload()
                if (needsBackgroundTracking(rules)) {
                    runCatching { platform.scheduler.startBackgroundTracking() }
                } else if (thisDevice().role != DeviceRole.SENTINEL) {
                    platform.scheduler.stopBackgroundTracking()
                }
            }
        }
        // Le moteur publie l'état des widgets à chaque changement visible.
        scope.launch {
            tracking.state
                .map { s -> s.tracked.map { Triple(it.record.id, it.proximity, it.lastSeenMs?.div(30_000)) } }
                .distinctUntilChanged()
                .collect { publishWidgets() }
        }
        platform.auth?.let { a ->
            scope.launch {
                a.state
                    .combine(status.map { it.syncConsent }) { st, consent -> st is AuthState.SignedIn && consent }
                    .distinctUntilChanged()
                    .collect { if (it) onSignedIn() }
            }
        }
        retryFailedSync(scope)
        loops =
            scope.launch {
                var minute = 0
                purgeExpired()
                while (isActive) {
                    delay(60_000)
                    minute++
                    runCatching { sentinel?.onMinute() }
                    runCatching { unknown.evaluate() }
                    // F-JRN-01 : un changement de réseau est relevé même écran Wi-Fi fermé.
                    if (!_status.value.demo) runCatching { wifi.sample() }
                    if (minute % 60 == 0) purgeExpired()
                    // F-SEN-13 : avec une sentinelle, la dernière détection doit dater de moins d'une minute.
                    val due = minute % 5 == 0 || store.appDevices().any { it.role == DeviceRole.SENTINEL }
                    if (due && sync?.status?.value !is SyncStatus.Failed) runCatching { syncNow() }
                }
            }
    }

    /** F-SYN-06 : après un échec, nouvel essai avec un délai croissant. */
    private fun retryFailedSync(scope: CoroutineScope) {
        val engine = sync ?: return
        scope.launch {
            engine.status.collect { s ->
                if (s is SyncStatus.Failed) {
                    delay((s.nextRetryMs - clock.nowMs()).coerceAtLeast(0))
                    runCatching { syncNow() }
                }
            }
        }
    }

    /** F-DAT-04 et F-JRN-05 : purge même sans scan en cours. */
    private suspend fun purgeExpired() {
        runCatching { store.purgeBefore(RetentionPolicy(store.settings().retentionDays).cutoffMs(clock.nowMs())) }
    }

    private fun applyLanguage(chosen: String?) {
        L10n.english = (chosen ?: platform.info.language.take(2)) == "en"
    }

    private fun targetFrom(custom: String?): ProbeTarget {
        custom
            ?.trim()
            ?.removePrefix("https://")
            ?.substringBefore('/')
            ?.takeIf(::isSingleHost)
            ?.let { return ProbeTarget(it, 443) }
        // Par défaut : la fonction ping du backend, qui répond 204 sans authentification.
        return platform.pingUrlHost?.let { ProbeTarget(it, 443, useHttp = true, path = "/functions/v1/ping") } ?: ProbeTarget.CONTROL
    }

    private suspend fun onSignedIn() {
        if (store.meta(META_LINKED) != "1") {
            // Première connexion sur ce téléphone : les données locales partent vers le compte.
            repo.enqueueEverything()
            store.putMeta(META_LINKED, "1")
        }
        thisDevice()
        runCatching { syncNow() }
        platform.scheduler.schedulePeriodicSync()
    }

    /** Lance le scan au premier plan (et le service de fond Android si des alertes existent). */
    fun startScan() {
        val s = scope ?: return
        tracking.start(s, if (_status.value.demo) demoScanner else platform.ble, _status.value.demo)
    }

    fun stopScan() = tracking.stop()

    /** Lecture ponctuelle de la batterie GATT d'un appareil suivi (F-BAT-01). */
    suspend fun readBattery(deviceId: String): Int? {
        val pid = store.trackedDevice(deviceId)?.platformId ?: return null
        // F-BAT-03 : une seule connexion GATT à la fois.
        val percent = gatt.withLock { (if (_status.value.demo) demoScanner else platform.ble).readBatteryLevel(pid) } ?: return null
        alertLowBattery(deviceId, percent)
        return percent
    }

    val adLog =
        AdLog { id ->
            tracking.state.value.tracked
                .any { it.record.platformId == id }
        }
    val lab = LabRecorder { platform.clock.nowMs() }

    suspend fun scanWifi() = delegatingWifi.scan()

    /** Vrai si l'hôte répond ; un nom d'hôte teste aussi la résolution DNS. */
    suspend fun reachable(host: String) = delegatingProber.probe(ProbeTarget(host, 443, useHttp = false), 3).lossPct < 100

    val api: LocalApi =
        LocalApi(
            now = { platform.clock.nowMs() },
            newId = { platform.ids.uuid() },
            // Ni adresse Bluetooth ni identifiant système ne sortent du téléphone.
            devicesJson = {
                val devices = tracking.state.value.tracked
                JsonArray(
                    devices.map { d ->
                        buildJsonObject {
                            put("id", d.record.id)
                            put("name", d.record.displayName)
                            put("rssi", d.rssi)
                            put("proximity", d.proximity.name)
                            put("lastSeenMs", d.lastSeenMs)
                        }
                    },
                ).toString()
            },
            eventsJson = {
                JsonArray(
                    store.journal().filter { it.deletedMs == null }.take(500).map { e ->
                        buildJsonObject {
                            put("deviceId", e.deviceId)
                            put("type", e.type.api)
                            put("occurredMs", e.occurredMs)
                        }
                    },
                ).toString()
            },
        )

    suspend fun gattServices(platformId: String) = gatt.withLock { activeScanner().gattServices(platformId) }

    suspend fun gattRead(
        platformId: String,
        serviceUuid: String,
        characteristicUuid: String,
    ) = gatt.withLock { activeScanner().gattRead(platformId, serviceUuid, characteristicUuid) }

    private fun activeScanner(): BleScanner = if (_status.value.demo) demoScanner else platform.ble

    /** F-BAT-02 : une alerte par épisode ; l'épisode se ferme quand la batterie remonte de 5 points. */
    private suspend fun alertLowBattery(
        deviceId: String,
        percent: Int,
    ) {
        val threshold = store.settings().lowBatteryPercent
        val key = "low_battery_$deviceId"
        if (percent >= threshold + 5) store.putMeta(key, null)
        if (percent >= threshold || store.meta(key) != null) return
        store.putMeta(key, "1")
        repo.log(JournalType.LOW_BATTERY, deviceId, clock.nowMs(), mapOf("battery" to percent.toString()))
        val name = store.trackedDevice(deviceId)?.displayName ?: return
        platform.notifier.show(AlertNotification(NotificationKind.LOW_BATTERY, deviceId, L10n.t(SharedStrings.lowBattery), "$name : $percent %", clock.nowMs()))
    }

    /** F-BLE-02 : les filtres se conservent d'un lancement à l'autre (local, jamais synchronisé). */
    fun setScanFilter(
        filter: DeviceFilter,
        order: SortOrder,
    ) {
        tracking.setFilter(filter, order)
        val saved =
            listOf(
                filter.minRssi ?: "",
                filter.hideUnnamed,
                filter.onlyInRange,
                order.name,
                filter.serviceUuid ?: "",
                filter.nameQuery,
            ).joinToString("|")
        scope?.launch { store.putMeta(META_SCAN_FILTER, saved) }
    }

    private suspend fun restoreScanFilter() {
        val p = store.meta(META_SCAN_FILTER)?.split("|", limit = 6)?.takeIf { it.size == 6 } ?: return
        tracking.setFilter(
            DeviceFilter(p[5], p[0].toIntOrNull(), p[4].ifEmpty { null }, p[1] == "true", p[2] == "true"),
            SortOrder.entries.firstOrNull { it.name == p[3] } ?: SortOrder.SIGNAL,
        )
    }

    suspend fun setDemo(enabled: Boolean) {
        store.putMeta(META_DEMO, if (enabled) "1" else null)
        // F-UX-04 : les appareils simulés ne restent pas dans la liste réelle.
        if (!enabled) store.trackedDevices().filter { it.platformId?.startsWith("DEMO:") == true }.forEach { repo.untrack(it.id) }
        _status.value = _status.value.copy(demo = enabled)
        if (tracking.state.value.scanning || enabled) startScan()
    }

    /** Relevés d'étalonnage des pièces (locaux, 50 au plus) : « pièce|sentinelle,pièce,rssi,date|… » (F-ROM-04). */
    suspend fun calibrationSamples(): List<CalibrationSample> =
        store.meta(META_CALIBRATION).orEmpty().lines().mapNotNull { line ->
            val parts = line.split('|')
            val readings =
                parts.drop(1).mapNotNull { r ->
                    val f = r.split('\t')
                    SentinelReading(
                        f[0],
                        f.getOrNull(1) ?: return@mapNotNull null,
                        f.getOrNull(2)?.toDoubleOrNull() ?: return@mapNotNull null,
                        f.getOrNull(3)?.toLongOrNull() ?: return@mapNotNull null,
                    )
                }
            if (readings.isEmpty()) null else CalibrationSample(parts[0], readings)
        }

    suspend fun addCalibrationSample(sample: CalibrationSample) {
        val all = (calibrationSamples() + sample).takeLast(50)
        store.putMeta(
            META_CALIBRATION,
            all.joinToString("\n") { s ->
                (
                    listOf(s.actualRoom) +
                        s.readings.map { "${it.sentinelId}\t${it.room}\t${it.smoothedRssi}\t${it.seenAtMs}" }
                ).joinToString("|") { it.replace('\n', ' ') }
            },
        )
    }

    suspend fun completeOnboarding() {
        store.putMeta(META_ONBOARDING, "1")
        _status.value = _status.value.copy(onboardingDone = true)
    }

    suspend fun setRole(
        role: DeviceRole,
        room: String?,
    ) {
        if (role == DeviceRole.SENTINEL && !canSentinel()) return
        if (role == DeviceRole.SENTINEL && store.appDevices().count { it.role == DeviceRole.SENTINEL && it.id != thisDevice().id } >= 5) {
            error(L10n.t(SharedStrings.atMost5SentinelsPer))
        }
        val updated = repo.setRole(thisDevice(), role, room)
        _status.value = _status.value.copy(thisDevice = updated)
        sentinel?.bind(updated)
        if (role == DeviceRole.SENTINEL) platform.scheduler.startBackgroundTracking()
    }

    suspend fun setLineMonitoring(
        enabled: Boolean,
        intervalMinutes: Int,
    ) {
        repo.updateSettings { it.copy(lineMonitoring = enabled, lineIntervalMinutes = intervalMinutes.coerceIn(1, 60)) }
        // Le planificateur système ne descend pas sous 15 min ; en dessous, la boucle de l'application prend le relais.
        if (enabled) platform.scheduler.scheduleLineMonitor(intervalMinutes.coerceAtLeast(15)) else platform.scheduler.cancelLineMonitor()
    }

    /** Points de la carte de couverture (F-WIF-04), gardés sur ce téléphone. */
    suspend fun heatPoints(): List<HeatPoint> = store.meta("heatmap")?.lines()?.mapNotNull(HeatPoint::decode) ?: emptyList()

    suspend fun saveHeatPoints(points: List<HeatPoint>) = store.putMeta("heatmap", points.joinToString("\n") { it.encode() }.ifEmpty { null })

    suspend fun shareImage(
        name: String,
        svg: String,
    ) = platform.sharer.share(name, "image/svg+xml", svg.encodeToByteArray())

    suspend fun sightings(trackedDeviceId: String) = platform.api?.sightings(trackedDeviceId) ?: emptyList()

    suspend fun checkVersion() {
        // Aucune requête réseau tant que la synchronisation n'est pas activée.
        val api = platform.api?.takeIf { _status.value.syncConsent } ?: return
        val policy =
            runCatching {
                api.minVersion(
                    platform.info.platform.name
                        .lowercase(),
                )
            }.getOrNull() ?: return
        val v = platform.info.appVersion
        _status.value =
            _status.value.copy(
                updateRequired = SemVer.isBelow(v, policy.minSupported),
                updateAvailable = policy.latest.takeIf { SemVer.isBelow(v, it) },
            )
    }

    private fun publishWidgets() {
        val items =
            tracking.state.value.tracked.take(4).map {
                WidgetItem(it.record.id, it.record.displayName, it.proximity.name, it.rssi, it.lastSeenMs)
            }
        platform.widgets.publish(WidgetSnapshot(items, platform.clock.nowMs()))
    }

    /** Déconnexion : les données locales restent, la file d'envoi est vidée (F-ACC-05). */
    suspend fun signOut(wipe: Boolean) {
        setSyncConsent(false)
        // Tant que la session est ouverte : sans jeton, ce téléphone ne reçoit plus rien.
        runCatching { platform.api?.deletePushToken(thisDevice().id) }
        platform.auth?.signOut()
        if (wipe) {
            api.revoke()
            lab.stop()
            store.wipe()
            _status.value = AppStatus(ready = true, onboardingDone = true)
        }
    }

    suspend fun deleteAccount() {
        platform.auth?.deleteAccount()
        api.revoke()
        lab.stop()
        store.wipe()
        _status.value = AppStatus(ready = true, onboardingDone = true)
    }

    /** F-DAT-04 : suppression totale, locale et distante. Si le serveur échoue, rien n'est effacé ici. */
    suspend fun eraseAllData() {
        if (isSignedIn()) platform.api?.eraseData()
        stopScan()
        platform.scheduler.stopBackgroundTracking()
        platform.scheduler.cancelLineMonitor()
        api.revoke()
        lab.stop()
        store.wipe()
        store.putMeta(META_ONBOARDING, "1")
        _status.value = AppStatus(ready = true, onboardingDone = true)
        sentinel?.bind(thisDevice())
        tracking.reload()
    }

    val platformKind: Platform get() = platform.info.platform

    companion object {
        /** F-NET-06 : une seule cible, ni liste ni plage d'adresses. */
        fun isSingleHost(value: String) =
            value.length <= 253 &&
                Regex("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)+").matches(value) &&
                !Regex(".*\\.\\d+-\\d+").matches(value)

        const val KEY_DEVICE_SALT = "device_salt"
        const val META_ONBOARDING = "onboarding_done"
        const val META_DEMO = "demo_mode"
        const val META_SCAN_FILTER = "scan_filter"
        const val META_CALIBRATION = "room_calibration"
        const val META_LINKED = "account_linked"
        const val META_SYNC_CONSENT = "sync_consent"
        const val META_SENTINEL_CONSENT = "sentinel_consent"
    }
}
