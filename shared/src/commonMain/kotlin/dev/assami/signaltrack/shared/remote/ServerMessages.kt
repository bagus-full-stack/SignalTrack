package dev.assami.signaltrack.shared.remote

import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.Msg

/** Message affiché pour un code d'erreur du serveur, dans la langue de l'application (F-UX-05). */
@Suppress("CyclomaticComplexMethod")
fun serverMessage(code: String): String =
    L10n.t(
        when (code) {
            "unauthorized" -> Msg("Session expirée ou non autorisée : reconnectez-vous.", "Session expired or not allowed: sign in again.")
            "invalid_payload" -> Msg("Requête refusée : données non valides.", "Request refused: invalid data.")
            "invalid_event" -> Msg("Alerte refusée : données non valides.", "Alert refused: invalid data.")
            "device_not_found" -> Msg("Appareil introuvable sur le serveur.", "Device not found on the server.")
            "file_not_found" -> Msg("Fichier introuvable.", "File not found.")
            "file_too_large" -> Msg("Rapport supérieur à 10 Mo.", "Report larger than 10 MB.")
            "payload_too_large" -> Msg("Envoi trop volumineux.", "Upload too large.")
            "link_limit_reached" -> Msg("20 liens actifs au maximum.", "At most 20 active links.")
            "link_not_found" -> Msg("Lien introuvable.", "Link not found.")
            "rate_limited" -> Msg("Trop de requêtes, réessayez plus tard.", "Too many requests, try again later.")
            "not_configured" -> Msg("Fonction non configurée sur le serveur.", "Feature not configured on the server.")
            "confirmation_required" -> Msg("Confirmation requise.", "Confirmation required.")
            "apple_exchange_failed" -> Msg("Apple a refusé la connexion.", "Apple refused the sign-in.")
            "invalid_credentials" -> Msg("E-mail ou mot de passe incorrect.", "Wrong email or password.")
            "user_already_exists" -> Msg("Un compte existe déjà avec cet e-mail.", "An account already exists with this email.")
            "email_not_confirmed" -> Msg("Confirmez d'abord votre adresse e-mail.", "Confirm your email address first.")
            "weak_password" -> Msg("Mot de passe trop faible.", "Password too weak.")
            "same_password" -> Msg("Choisissez un mot de passe différent de l'ancien.", "Choose a password different from the old one.")
            "otp_expired" -> Msg("Code ou lien expiré.", "Code or link expired.")
            "over_email_send_rate_limit" -> Msg("Trop d'e-mails envoyés, réessayez plus tard.", "Too many emails sent, try again later.")
            "over_request_rate_limit" -> Msg("Trop de requêtes, réessayez plus tard.", "Too many requests, try again later.")
            "identity_already_exists" -> Msg("Ce compte externe est déjà associé.", "This external account is already linked.")
            "single_identity_not_deletable" -> Msg("Impossible de retirer la dernière méthode de connexion.", "You cannot remove the last sign-in method.")
            "email_address_invalid" -> Msg("Adresse e-mail non valide.", "Invalid email address.")
            else -> Msg("Erreur du serveur ($code).", "Server error ($code).")
        },
    )
