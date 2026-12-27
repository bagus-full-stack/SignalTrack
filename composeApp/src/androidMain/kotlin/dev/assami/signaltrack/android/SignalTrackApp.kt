package dev.assami.signaltrack.android

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import dev.assami.signaltrack.BuildConfig
import dev.assami.signaltrack.android.widget.GlanceWidgetBridge
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.PlatformServices
import dev.assami.signaltrack.shared.platform.RandomIds
import dev.assami.signaltrack.shared.platform.android.AndroidClassicScanner
import dev.assami.signaltrack.shared.platform.android.AndroidClock
import dev.assami.signaltrack.shared.platform.android.AndroidDeviceInfo
import dev.assami.signaltrack.shared.platform.android.AndroidFileSharer
import dev.assami.signaltrack.shared.platform.android.AndroidLocationProvider
import dev.assami.signaltrack.shared.platform.android.AndroidNetworkStatus
import dev.assami.signaltrack.shared.platform.android.AndroidNotifier
import dev.assami.signaltrack.shared.platform.android.AndroidPdfRenderer
import dev.assami.signaltrack.shared.platform.android.AndroidWifiProvider
import dev.assami.signaltrack.shared.platform.android.DatabaseFactory
import dev.assami.signaltrack.shared.platform.android.KeystoreSecureStore
import dev.assami.signaltrack.shared.platform.android.androidRadioState
import dev.assami.signaltrack.shared.platform.android.screenOffScan
import dev.assami.signaltrack.shared.platform.kable.KableBleScanner
import dev.assami.signaltrack.shared.platform.ktor.KtorProber
import dev.assami.signaltrack.shared.platform.screenOffTargets
import dev.assami.signaltrack.shared.remote.supabase.BackendConfig
import dev.assami.signaltrack.shared.remote.supabase.SupabaseAuthService
import dev.assami.signaltrack.shared.remote.supabase.SupabaseRemoteSync
import dev.assami.signaltrack.shared.remote.supabase.SupabaseServerApi
import dev.assami.signaltrack.shared.remote.supabase.createBackendClient
import dev.assami.signaltrack.shared.store.sql.SqlDelightLocalStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map

/** Application : assemble les services une seule fois pour l'activité, le service et les tâches. */
class SignalTrackApp : Application() {
    lateinit var graph: AppGraph
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        val clock = AndroidClock()
        val secure = KeystoreSecureStore(this)
        val url = BuildConfig.SUPABASE_URL
        val configured = url.startsWith("https://") && !url.contains("example.invalid")
        val client = if (configured) createBackendClient(BackendConfig(url, BuildConfig.SUPABASE_ANON_KEY, BuildConfig.GOOGLE_WEB_CLIENT_ID)) else null
        val api = client?.let { SupabaseServerApi(it, "$url/functions/v1") }
        graph =
            AppGraph(
                PlatformServices(
                    clock = clock,
                    ble =
                        KableBleScanner(
                            clock,
                            scope,
                            radio = { androidRadioState(this) },
                            targets =
                                screenOffScan(this) {
                                    graph.store.observeTrackedDevices().map { list ->
                                        // Un identifiant qui n'est pas une adresse ferait échouer tout le scan.
                                        val addresses =
                                            list
                                                .filter { it.deletedMs == null }
                                                .mapNotNull { it.platformId }
                                                .filter(BluetoothAdapter::checkBluetoothAddress)
                                        val nearby = graph.tracking.state.value.nearby
                                        screenOffTargets(addresses, nearby.filter { it.platformId in addresses }.flatMap { it.serviceUuids })
                                    }
                                },
                        ),
                    wifi = AndroidWifiProvider(this),
                    classic = AndroidClassicScanner(this),
                    location = AndroidLocationProvider(this),
                    prober = KtorProber(KtorProber.client(HttpClient(OkHttp)), AndroidNetworkStatus(this)),
                    notifier = AndroidNotifier(this) { Intent(this, MainActivity::class.java) },
                    info = AndroidDeviceInfo(this, BuildConfig.VERSION_NAME),
                    secure = secure,
                    ids = RandomIds(),
                    sharer = AndroidFileSharer(this),
                    pdf = AndroidPdfRenderer(),
                    widgets = GlanceWidgetBridge(this, scope),
                    scheduler = AndroidScheduler(this),
                    store = SqlDelightLocalStore(DatabaseFactory.driver(this, secure)),
                    auth = if (client != null && api != null) SupabaseAuthService(client, api, scope) else null,
                    api = api,
                    remote = client?.let { SupabaseRemoteSync(it) },
                    pingUrlHost = if (configured) url.removePrefix("https://").substringBefore('/') else null,
                ),
            )
        graph.start(scope)
        AndroidScheduler(this).resumeIfNeeded(graph, scope)
    }
}

val android.content.Context.graph: AppGraph get() = (applicationContext as SignalTrackApp).graph
