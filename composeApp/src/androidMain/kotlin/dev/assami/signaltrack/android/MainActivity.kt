package dev.assami.signaltrack.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.Scopes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.messaging.FirebaseMessaging
import dev.assami.signaltrack.BuildConfig
import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.shared.auth.AuthState
import dev.assami.signaltrack.shared.auth.SocialProvider
import dev.assami.signaltrack.shared.remote.supabase.SupabaseAuthService
import dev.assami.signaltrack.ui.App
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Permissions
import dev.assami.signaltrack.ui.PlatformUi
import dev.assami.signaltrack.ui.i18n.UiStrings
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.TimeZone

class MainActivity :
    ComponentActivity(),
    PlatformUi {
    private val perms = MutableStateFlow(Permissions())
    override val permissions: StateFlow<Permissions> = perms
    private val deepLinkDevice = MutableStateFlow<String?>(null)

    private val requestMany =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            refresh()
            // Refus définitif : Android ne réaffiche plus la demande, seuls les réglages permettent d'y revenir (F-UX-01).
            if (results.any { !it.value && !shouldShowRequestPermissionRationale(it.key) }) openAppSettings()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        refresh()
        setContent {
            val device = deepLinkDevice.collectAsState().value
            App(graph, this, Locale.getDefault().language, device)
        }
        // F-WGT-03 : un raccourci par appareil suivi, qui ouvre directement son radar.
        lifecycleScope.launch {
            graph.store.observeTrackedDevices().map { list -> list.take(4).map { it.id to it.displayName } }.distinctUntilChanged().collect { list ->
                ShortcutManagerCompat.setDynamicShortcuts(
                    this@MainActivity,
                    list.map { (id, name) ->
                        ShortcutInfoCompat
                            .Builder(this@MainActivity, id)
                            .setShortLabel(name)
                            .setIcon(IconCompat.createWithResource(this@MainActivity, android.R.drawable.ic_menu_compass))
                            .setIntent(Intent(this@MainActivity, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("device_id", "radar:$id"))
                            .build()
                    },
                )
            }
        }
        // Jeton FCM enregistré dès qu'un compte est connecté.
        lifecycleScope.launch {
            // Après connexion et consentement aux services de sentinelle seulement.
            graph.status
                .map { it.sentinelConsent }
                .distinctUntilChanged()
                .combine(graph.auth?.state ?: return@launch) { consent, st ->
                    consent &&
                        st is AuthState.SignedIn
                }.collect { ready ->
                    if (ready) {
                        runCatching {
                            FirebaseMessaging.getInstance().token.addOnSuccessListener { t ->
                                lifecycleScope.launch { PushService.registerToken(application as SignalTrackApp, t) }
                            }
                        }
                    }
                }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        super.onStop()
        lifecycleScope.launch { graph.tracking.flush() }
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        (graph.auth as? SupabaseAuthService)?.client?.handleDeeplinks(intent)
        intent.getStringExtra("device_id")?.let { deepLinkDevice.value = it }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun bluetoothPerms() =
        if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private fun wifiPerms(): Array<String> {
        // Android exige la localisation précise pour les résultats de scan, même avec NEARBY_WIFI_DEVICES.
        val location = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        return if (Build.VERSION.SDK_INT >= 33) location + Manifest.permission.NEARBY_WIFI_DEVICES else location
    }

    private fun refresh() {
        val pm = getSystemService(PowerManager::class.java)
        perms.value =
            Permissions(
                bluetooth = bluetoothPerms().all(::granted),
                notifications = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS),
                wifiDetails = wifiPerms().all(::granted),
                background = pm.isIgnoringBatteryOptimizations(packageName),
                bluetoothAsked = true,
            )
    }

    override fun request(kind: PermissionKind) {
        when (kind) {
            PermissionKind.BLUETOOTH -> {
                requestMany.launch(bluetoothPerms())
            }

            PermissionKind.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= 33) requestMany.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }

            PermissionKind.WIFI_DETAILS -> {
                requestMany.launch(wifiPerms())
            }

            PermissionKind.BACKGROUND -> {
                runCatching {
                    // Exemption d'optimisation batterie : justifiée pour une sentinelle (politique Google Play « appareil connecté »).
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }
            }
        }
    }

    override fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    override fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    override fun shareText(text: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    private val tone by lazy { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 60) }

    override fun radarPulse(
        sound: Boolean,
        vibrate: Boolean,
    ) {
        if (sound) tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 60)
        // Retour haptique système : aucune permission de vibration à demander.
        if (vibrate) window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    override fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun utcOffsetMinutes(): Int = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000

    override val webBaseUrl: String = BuildConfig.WEB_BASE_URL
    override val isIos = false

    /** Google : Credential Manager, jeton d'identité avec nonce ; Apple : navigateur (pas d'API native sur Android). */
    override fun nativeSignIn(
        provider: SocialProvider,
        onError: (String) -> Unit,
    ): Boolean {
        if (provider != SocialProvider.GOOGLE || BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) return false
        val auth = graph.auth ?: return false
        val rawNonce = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val hashed = MessageDigest.getInstance("SHA-256").digest(rawNonce.toByteArray()).joinToString("") { "%02x".format(it) }
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).setNonce(hashed).build()
        lifecycleScope.launch {
            try {
                val result = CredentialManager.create(this@MainActivity).getCredential(this@MainActivity, GetCredentialRequest(listOf(option)))
                val token = GoogleIdTokenCredential.createFrom(result.credential.data).idToken
                auth.signInWithIdToken(SocialProvider.GOOGLE, token, rawNonce, null)
            } catch (_: GetCredentialCancellationException) {
                // L'utilisateur a fermé la fenêtre : rien à signaler.
            } catch (e: Exception) {
                onError(e.message ?: t(UiStrings.googleSignInFailed))
            }
        }
        return true
    }

    private var googleConsent: CompletableDeferred<Intent?>? = null
    private val googleConsentLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            googleConsent?.complete(it.data)
        }

    /** Sans jeton (refus, pas de services Google), la suppression continue : l'écran indique la révocation manuelle. */
    override suspend fun prepareAccountDeletion() {
        val auth = graph.auth ?: return
        val account = (auth.state.value as? AuthState.SignedIn)?.account ?: return
        if ("google" !in account.providers) return
        runCatching {
            val client = Identity.getAuthorizationClient(this)
            var result = client.authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(Scopes.EMAIL))).build()).await()
            result.pendingIntent?.takeIf { result.hasResolution() }?.let { intent ->
                val answer = CompletableDeferred<Intent?>().also { googleConsent = it }
                googleConsentLauncher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                result = client.getAuthorizationResultFromIntent(answer.await())
            }
            result.accessToken?.let { auth.storeGoogleToken(it) }
        }
    }
}
