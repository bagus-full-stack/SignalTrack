package dev.assami.signaltrack.shared.platform.ios

import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.BackgroundScheduler
import dev.assami.signaltrack.shared.PlatformServices
import dev.assami.signaltrack.shared.auth.AuthState
import dev.assami.signaltrack.shared.auth.SocialProvider
import dev.assami.signaltrack.shared.platform.DeviceInfo
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.NetworkStatus
import dev.assami.signaltrack.shared.platform.Notifier
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.platform.RandomIds
import dev.assami.signaltrack.shared.platform.SecureStore
import dev.assami.signaltrack.shared.platform.WidgetBridge
import dev.assami.signaltrack.shared.platform.WifiProvider
import dev.assami.signaltrack.shared.platform.kable.KableBleScanner
import dev.assami.signaltrack.shared.platform.ktor.KtorProber
import dev.assami.signaltrack.shared.remote.supabase.BackendConfig
import dev.assami.signaltrack.shared.remote.supabase.SupabaseAuthService
import dev.assami.signaltrack.shared.remote.supabase.SupabaseRemoteSync
import dev.assami.signaltrack.shared.remote.supabase.SupabaseServerApi
import dev.assami.signaltrack.shared.remote.supabase.createBackendClient
import dev.assami.signaltrack.shared.store.sql.SqlDelightLocalStore
import io.github.jan.supabase.auth.handleDeeplinks
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSURL
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

/**
 * Point d'entrée appelé depuis Swift : les services propres à iOS (Keychain, Wi-Fi, notifications,
 * partage, PDF, widgets, BGTaskScheduler) sont implémentés en Swift et passés ici.
 */
object IosBootstrap {
    lateinit var graph: AppGraph
        private set
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start(
        backendUrl: String,
        anonKey: String,
        secure: SecureStore,
        databaseHexKey: String,
        wifi: WifiProvider,
        network: NetworkStatus,
        notifier: Notifier,
        info: DeviceInfo,
        sharer: FileSharer,
        pdf: PdfRenderer,
        widgets: WidgetBridge,
        scheduler: BackgroundScheduler,
    ): AppGraph {
        if (::graph.isInitialized) return graph
        val clock = IosClock()
        val configured = backendUrl.startsWith("https://") && !backendUrl.contains("example.invalid")
        val client = if (configured) createBackendClient(BackendConfig(backendUrl, anonKey, googleServerClientId = null)) else null
        val api = client?.let { SupabaseServerApi(it, "$backendUrl/functions/v1") }
        val http = HttpClient(Darwin)
        graph =
            AppGraph(
                PlatformServices(
                    clock = clock,
                    ble = KableBleScanner(clock, scope, radio = ::iosRadioState),
                    wifi = wifi,
                    prober = KtorProber(KtorProber.client(http), network),
                    notifier = notifier,
                    info = info,
                    secure = secure,
                    ids = RandomIds(),
                    sharer = sharer,
                    pdf = pdf,
                    widgets = widgets,
                    scheduler = scheduler,
                    store = SqlDelightLocalStore(IosDatabaseFactory.driver(databaseHexKey)),
                    auth = if (client != null && api != null) SupabaseAuthService(client, api, scope) else null,
                    api = api,
                    remote = client?.let { SupabaseRemoteSync(it) },
                    location = IosLocationProvider(),
                    pingUrlHost = if (configured) backendUrl.removePrefix("https://").substringBefore('/') else null,
                ),
            )
        graph.start(scope)
        // F-DAT-01 : iOS suspend l'application, les mesures en tampon sont écrites avant.
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, null) { _ ->
            scope.launch { graph.tracking.flush() }
        }
        // Jeton APNs reçu avant la connexion : enregistré dès qu'un compte est connecté.
        graph.auth?.let { auth ->
            scope.launch {
                auth.state
                    .combine(graph.status.map { it.sentinelConsent }) { st, consent -> st is AuthState.SignedIn && consent }
                    .distinctUntilChanged()
                    .collect { if (it) pushToken?.let { t -> registerPushToken(t) } }
            }
        }
        return graph
    }

    private var pushToken: String? = null

    /** Retour OAuth par lien profond (signaltrack://auth#access_token=…). */
    fun handleDeepLink(url: String) {
        val auth = graph.auth as? SupabaseAuthService ?: return
        NSURL.URLWithString(url)?.let { auth.client.handleDeeplinks(it) }
    }

    /** Connexion native Apple (AuthenticationServices) : jeton, nonce brut et code d'autorisation. */
    fun signInWithApple(
        idToken: String,
        rawNonce: String,
        authorizationCode: String?,
        completion: (String?) -> Unit,
    ) {
        val auth = graph.auth ?: return completion("Aucun serveur configuré")
        scope.launch {
            val error = runCatching { auth.signInWithIdToken(SocialProvider.APPLE, idToken, rawNonce, authorizationCode) }.exceptionOrNull()
            completion(error?.message)
        }
    }

    /** Google sur iOS : parcours navigateur (ASWebAuthenticationSession géré par supabase-kt). */
    fun signInWithGoogleBrowser(completion: (String?) -> Unit) {
        val auth = graph.auth ?: return completion("Aucun serveur configuré")
        scope.launch { completion(runCatching { auth.signInWith(SocialProvider.GOOGLE) }.exceptionOrNull()?.message) }
    }

    /** Jeton de session partagé avec l'extension de notification (confirmation de réception hors application). */
    fun currentAccessToken(): String? = graph.auth?.accessToken()

    /** Réception APNs (AppDelegate / Notification Service Extension). */
    fun onPush(
        data: Map<String, String>,
        title: String?,
        body: String?,
        showLocally: Boolean,
        completion: (Boolean) -> Unit,
    ) {
        val handler = graph.push ?: return completion(false)
        scope.launchAndComplete(completion) { handler.onMessage(data, title, body, showLocally) }
    }

    /** Bouton d'une notification (F-TRK-02, F-SEN-10) : [key] est l'empreinte ou l'identifiant de notification. */
    fun onNotificationAction(
        action: String,
        key: String,
        completion: (Boolean) -> Unit,
    ) {
        scope.launchAndComplete(completion) {
            when (action) {
                "KNOWN" -> graph.unknown.markKnown(key)
                "IGNORE" -> graph.unknown.ignore(key)
                "SEEN" -> graph.platform.api?.ackNotification(key, seen = true)
            }
            true
        }
    }

    fun registerPushToken(token: String) {
        pushToken = token
        scope.launchSafe {
            val api = graph.platform.api ?: return@launchSafe
            if (graph.canSentinel()) api.registerPushToken(graph.thisDevice().id, "ios", token)
        }
    }

    /** BGAppRefreshTask / BGProcessingTask : synchronisation et sonde de ligne, en moins de 30 s. */
    fun runBackgroundRefresh(completion: (Boolean) -> Unit) {
        scope.launchAndComplete(completion) {
            runCatching { graph.syncNow() }
            runCatching { graph.sentinel?.onMinute() }
            if (graph.store.settings().lineMonitoring) runCatching { graph.line.runOnce() }
            true
        }
    }
}

private fun CoroutineScope.launchSafe(block: suspend () -> Unit) {
    launch { runCatching { block() } }
}

private fun CoroutineScope.launchAndComplete(
    completion: (Boolean) -> Unit,
    block: suspend () -> Boolean,
) {
    launch { completion(runCatching { block() }.getOrDefault(false)) }
}
