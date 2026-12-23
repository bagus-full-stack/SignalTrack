package dev.assami.signaltrack.shared.auth

import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.shared.SharedStrings
import kotlinx.coroutines.flow.StateFlow

data class Account(
    val userId: String,
    val email: String?,
    val providers: List<String>,
)

sealed class AuthState {
    data object Loading : AuthState()

    /** Utilisation sans compte : tout reste sur le téléphone (F-ACC-01). */
    data object Guest : AuthState()

    data class SignedIn(
        val account: Account,
    ) : AuthState()
}

enum class SocialProvider { GOOGLE, APPLE }

/**
 * Comptes (section 5.9) : e-mail + mot de passe, Google, Apple. Les liaisons de comptes sont
 * manuelles côté serveur (config.toml) ; la suppression révoque aussi les jetons Apple (TN3194) et Google.
 */
interface AuthService {
    val state: StateFlow<AuthState>

    suspend fun signInWithEmail(
        email: String,
        password: String,
    )

    suspend fun signUpWithEmail(
        email: String,
        password: String,
    )

    suspend fun sendPasswordReset(email: String)

    /** Valide le code reçu par e-mail puis enregistre le nouveau mot de passe. */
    suspend fun resetPassword(
        email: String,
        code: String,
        newPassword: String,
    )

    /** Connexion par le navigateur (OAuth + lien profond) : repli universel. */
    suspend fun signInWith(provider: SocialProvider)

    /**
     * Connexion native : jeton d'identité obtenu par Credential Manager (Google, Android) ou
     * AuthenticationServices (Apple, iOS). Pour Apple, le code d'autorisation est envoyé au serveur
     * afin de pouvoir révoquer l'accès lors de la suppression du compte (TN3194).
     */
    suspend fun signInWithIdToken(
        provider: SocialProvider,
        idToken: String,
        rawNonce: String?,
        authorizationCode: String?,
    )

    /** Confie au serveur un jeton Google frais, révoqué à la suppression du compte (F-ACC-10). */
    suspend fun storeGoogleToken(token: String)

    /** Lien de connexion à usage unique envoyé par e-mail (F-ACC-06). */
    suspend fun sendMagicLink(email: String)

    /** Associe une autre méthode de connexion au compte ouvert (F-ACC-09). */
    suspend fun linkProvider(provider: SocialProvider)

    /** Retire une méthode ; le serveur refuse de retirer la dernière. */
    suspend fun unlinkProvider(provider: String)

    suspend fun signOut()

    suspend fun deleteAccount()

    fun accessToken(): String?
}

object PasswordRules {
    const val MIN_LENGTH = 10

    fun problems(password: String): List<String> =
        buildList {
            if (password.length < MIN_LENGTH) add(t(SharedStrings.atLeastCharacters(MIN_LENGTH)))
            if (password.none { it.isDigit() }) add(t(SharedStrings.atLeastOneDigit))
            if (password.none { it.isLetter() }) add(t(SharedStrings.atLeastOneLetter))
        }

    fun isValidEmail(email: String) = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$").matches(email.trim())
}
