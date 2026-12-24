package dev.assami.signaltrack.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

enum class PermissionKind { BLUETOOTH, NOTIFICATIONS, WIFI_DETAILS, BACKGROUND }

/** Autorisations utiles, expliquées une par une avant la demande système (F-UX-02). */
data class Permissions(
    val bluetooth: Boolean = false,
    val notifications: Boolean = false,
    val wifiDetails: Boolean = false,
    val background: Boolean = false,
    /** iOS : faux tant que l'utilisateur n'a pas répondu (la demande n'a lieu qu'une fois). */
    val bluetoothAsked: Boolean = false,
)

/** Ce que l'interface demande à la plateforme. */
interface PlatformUi {
    val permissions: StateFlow<Permissions>

    fun request(kind: PermissionKind)

    fun openAppSettings()

    fun openUrl(url: String)

    /** Feuille de partage du système pour un texte (lien de partage). */
    fun shareText(text: String)

    /** Impulsion du mode radar (F-ANA-02). */
    fun radarPulse(
        sound: Boolean,
        vibrate: Boolean,
    )

    fun keepScreenOn(on: Boolean)

    /** Décalage horaire local, pour afficher les heures (HH:MM). */
    fun utcOffsetMinutes(): Int

    val webBaseUrl: String
    val isIos: Boolean

    /**
     * Connexion native : Google par Credential Manager (Android), Apple par AuthenticationServices (iOS).
     * Renvoie faux si elle n'est pas disponible ; l'interface passe alors par le navigateur.
     */
    fun nativeSignIn(
        provider: dev.assami.signaltrack.shared.auth.SocialProvider,
        onError: (String) -> Unit,
    ): Boolean

    /** Android : confie au serveur un jeton Google frais avant la suppression du compte (F-ACC-10). */
    suspend fun prepareAccountDeletion() {}
}

val LocalPlatformUi = staticCompositionLocalOf<PlatformUi> { error("PlatformUi non fourni") }

/** Retour système (Android) ; geste de retour géré par la navigation sur iOS. */
@Composable
expect fun PlatformBackHandler(
    enabled: Boolean,
    onBack: () -> Unit,
)

/** Icônes de la barre d'état lisibles sur le thème choisi dans l'application. */
@Composable
expect fun SystemBarIcons(dark: Boolean)
