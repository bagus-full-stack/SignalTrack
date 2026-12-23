package dev.assami.signaltrack.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.ComposeUIViewController
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.auth.SocialProvider
import dev.assami.signaltrack.ui.App
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Permissions
import dev.assami.signaltrack.ui.PlatformUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.NSURL
import platform.Foundation.currentLocale
import platform.Foundation.languageCode
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMT
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIViewController

/**
 * Pont Swift ↔ Compose. Swift fournit les demandes d'autorisation (CoreBluetooth, notifications,
 * localisation pour le SSID) et la connexion native Apple / Google, puis met à jour [setPermissions].
 */
class IosPlatformUi(
    private val onRequest: (String) -> Unit,
    private val onSignIn: (String) -> Unit,
    override val webBaseUrl: String,
) : PlatformUi {
    private val state = MutableStateFlow(Permissions())
    override val permissions: StateFlow<Permissions> = state
    val deepLinkDevice = MutableStateFlow<String?>(null)

    fun setPermissions(
        bluetooth: Boolean,
        notifications: Boolean,
        wifiDetails: Boolean,
        bluetoothAsked: Boolean,
    ) {
        state.value = Permissions(bluetooth, notifications, wifiDetails, background = true, bluetoothAsked = bluetoothAsked)
    }

    override fun request(kind: PermissionKind) {
        if (kind == PermissionKind.BLUETOOTH && state.value.bluetoothAsked && !state.value.bluetooth) return openAppSettings()
        onRequest(kind.name.lowercase())
    }

    override fun openAppSettings() = openUrl("app-settings:")

    override fun openUrl(url: String) {
        NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null) }
    }

    override fun shareText(text: String) {
        val vc = UIActivityViewController(listOf(text), null)
        UIApplication.sharedApplication.keyWindow
            ?.rootViewController
            ?.presentViewController(vc, true, null)
    }

    override fun radarPulse(
        sound: Boolean,
        vibrate: Boolean,
    ) {
        if (sound) AudioServicesPlaySystemSound(1104u)
        if (vibrate) UIImpactFeedbackGenerator().impactOccurred()
    }

    override fun keepScreenOn(on: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = on
    }

    override fun utcOffsetMinutes(): Int = (NSTimeZone.localTimeZone.secondsFromGMT / 60).toInt()

    override val isIos = true

    override fun nativeSignIn(
        provider: SocialProvider,
        onError: (String) -> Unit,
    ): Boolean {
        onSignIn(provider.name.lowercase())
        return true
    }
}

@Suppress("ktlint:standard:function-naming") // nom attendu par le code Swift
fun MainViewController(
    graph: AppGraph,
    platform: IosPlatformUi,
): UIViewController =
    ComposeUIViewController {
        val device by platform.deepLinkDevice.collectAsState()
        App(graph, platform, NSLocale.currentLocale.languageCode, device)
    }
