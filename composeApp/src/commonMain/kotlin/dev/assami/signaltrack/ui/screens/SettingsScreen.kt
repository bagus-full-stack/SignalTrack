package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.alerts.QuietHours
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.sentinel.SentinelStatus
import dev.assami.signaltrack.core.signal.FilterKind
import dev.assami.signaltrack.shared.auth.AuthState
import dev.assami.signaltrack.shared.auth.PasswordRules
import dev.assami.signaltrack.shared.auth.SocialProvider
import dev.assami.signaltrack.shared.model.AppDeviceRecord
import dev.assami.signaltrack.shared.model.ThemeMode
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.shared.sync.SyncStatus
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.LocalSnackbar
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BannerTone
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.NavRow
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SliderRow
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.i18n.trIn
import dev.assami.signaltrack.ui.rememberAction
import kotlinx.coroutines.flow.first

@Composable
fun SettingsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val platform = LocalPlatformUi.current
    val act = rememberAction()
    val now = rememberNow(30_000)
    val s by graph.store.observeSettings().collectAsState(UserSettings())
    val status by graph.status.collectAsState()
    val auth = graph.auth?.state?.collectAsState()
    val sync = graph.sync?.status?.collectAsState()
    val perms by platform.permissions.collectAsState()
    fun save(change: (UserSettings) -> UserSettings) = act { graph.repo.updateSettings(change) }
    var eraseAsk by remember { mutableStateOf(false) }
    if (eraseAsk) AlertDialog(
        onDismissRequest = { eraseAsk = false },
        title = { Text(tr("Tout supprimer ?", "Delete everything?")) },
        text = { Text(tr("Appareils suivis, mesures, journal, notes et réglages seront effacés de ce téléphone et, si la synchronisation est active, du serveur. C'est définitif.",
            "Tracked devices, readings, log, notes and settings will be erased from this phone and, if sync is on, from the server. This cannot be undone.")) },
        confirmButton = { TextButton(onClick = { eraseAsk = false; act { graph.eraseAllData() } }) { Text(tr("Supprimer", "Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { eraseAsk = false }) { Text(tr("Annuler", "Cancel")) } },
    )

    Screen(tr("Réglages", "Settings")) {
        // --- Compte ---------------------------------------------------------------------------
        item {
            SectionCard(tr("Compte", "Account")) {
                when (val a = auth?.value) {
                    null -> Text(tr("Mode local : aucun serveur n'est configuré, tout reste sur ce téléphone.", "Local mode: no server configured, everything stays on this phone."))
                    is AuthState.SignedIn -> {
                        NavRow(Icons.Outlined.AccountCircle, a.account.email ?: tr("Connecté", "Signed in"), if (status.syncConsent) syncLabel(sync?.value, now) else tr("Synchronisation désactivée", "Sync is off")) { nav.go(Route.Account) }
                    }
                    else -> NavRow(Icons.Outlined.AccountCircle, tr("Se connecter", "Sign in"),
                        tr("Facultatif : synchronise vos appareils et active les sentinelles", "Optional: syncs your devices and enables sentinels")) { nav.go(Route.Account) }
                }
            }
        }

        // --- Ce téléphone -----------------------------------------------------------------------
        item {
            SectionCard(tr("Ce téléphone", "This phone")) {
                val d = status.thisDevice
                Text(tr("Rôle", "Role"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(
                    listOf(DeviceRole.RECEIVER.name to tr("Mon téléphone", "My phone"), DeviceRole.SENTINEL.name to tr("Sentinelle", "Sentinel")),
                    (d?.role ?: DeviceRole.RECEIVER).name,
                ) { r ->
                    if (r == DeviceRole.SENTINEL.name && !graph.canSentinel()) nav.go(Route.Sentinels) else act { graph.setRole(DeviceRole.valueOf(r), d?.room) }
                }
                Text(
                    if (d?.role == DeviceRole.SENTINEL) tr("Ce téléphone reste à la maison et prévient vos autres téléphones.", "This phone stays home and warns your other phones.")
                    else tr("Vous recevez les alertes de vos sentinelles.", "You receive alerts from your sentinels."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NavRow(Icons.Outlined.Sensors, tr("Sentinelles et pièces", "Sentinels & rooms"), tr("Où sont vos objets dans la maison", "Where your things are at home")) {
                    nav.go(Route.Sentinels)
                }
            }
        }

        // --- Notifications -----------------------------------------------------------------------
        item {
            SectionCard(tr("Notifications", "Notifications")) {
                if (!perms.notifications) Banner(tr("Les notifications sont désactivées.", "Notifications are off."), BannerTone.WARNING, tr("Activer", "Turn on")) {
                    platform.request(PermissionKind.NOTIFICATIONS)
                }
                SwitchRow(tr("Notifications discrètes", "Discreet notifications"),
                    tr("Masque le nom des appareils sur l'écran verrouillé.", "Hides device names on the lock screen."), s.discreetNotifications) { v -> save { it.copy(discreetNotifications = v) } }
                SwitchRow(tr("Heures calmes", "Quiet hours"), tr("Alertes silencieuses la nuit, toujours notées dans l'activité.", "Silent alerts at night, still logged in Activity."),
                    s.quietHours != null) { v -> save { it.copy(quietHours = if (v) QuietHours(22 * 60, 7 * 60) else null) } }
                s.quietHours?.let { q ->
                    var start by remember(q) { mutableFloatStateOf(q.startMinute / 60f) }
                    var end by remember(q) { mutableFloatStateOf(q.endMinute / 60f) }
                    SliderRow(tr("Début", "Start"), "${start.toInt()} h", start, 0f..23f, 22, { start = it }) { save { it.copy(quietHours = QuietHours(start.toInt() * 60, end.toInt() * 60)) } }
                    SliderRow(tr("Fin", "End"), "${end.toInt()} h", end, 0f..23f, 22, { end = it }) { save { it.copy(quietHours = QuietHours(start.toInt() * 60, end.toInt() * 60)) } }
                }
                if (graph.hasBackend) SwitchRow(tr("E-mail de secours", "Backup e-mail"),
                    tr("Si une alerte de sentinelle n'est pas reçue en 2 minutes.", "If a sentinel alert isn't received within 2 minutes."), s.emailFallback) { v -> save { it.copy(emailFallback = v) } }
            }
        }

        // --- Signal ----------------------------------------------------------------------------
        item {
            SectionCard(tr("Mesure du signal", "Signal measurement")) {
                Text(tr("Lissage", "Smoothing"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(FilterKind.MOVING_AVERAGE.name to tr("Moyenne", "Average"), FilterKind.KALMAN.name to "Kalman"), s.filterKind.name) { k ->
                    save { it.copy(filterKind = FilterKind.valueOf(k)) }
                }
                var window by remember(s.filterWindow) { mutableFloatStateOf(s.filterWindow.toFloat()) }
                SliderRow(tr("Réactivité", "Responsiveness"), if (window <= 5) tr("rapide", "fast") else if (window <= 12) tr("équilibrée", "balanced") else tr("stable", "steady"),
                    window, 3f..20f, 16, { window = it }) { save { it.copy(filterWindow = window.toInt()) } }
                var gone by remember(s.outOfRangeSeconds) { mutableFloatStateOf(s.outOfRangeSeconds.toFloat()) }
                SliderRow(tr("Hors de portée après", "Out of range after"), "${gone.toInt()} s", gone, 10f..300f, 0, { gone = (it / 5).toInt() * 5f }) {
                    save { it.copy(outOfRangeSeconds = gone.toInt()) }
                }
                var near by remember(s.veryCloseOffset) { mutableFloatStateOf(s.veryCloseOffset.toFloat()) }
                SliderRow(tr("Seuil « très proche »", "“Very close” threshold"), "+${near.toInt()} dB", near, 0f..20f, 0, { near = it.toInt().toFloat() }) {
                    save { it.copy(veryCloseOffset = near.toInt()) }
                }
                var close by remember(s.closeOffset) { mutableFloatStateOf(s.closeOffset.toFloat()) }
                SliderRow(tr("Seuil « proche »", "“Close” threshold"), "−${close.toInt()} dB", close, 3f..30f, 0, { close = it.toInt().toFloat() }) {
                    save { it.copy(closeOffset = close.toInt()) }
                }
                SwitchRow(tr("Signal en pourcentage", "Signal as a percentage"), tr("Au lieu des dBm.", "Instead of dBm."), checked = s.signalInPercent) { v ->
                    save { it.copy(signalInPercent = v) }
                }
                var thr by remember(s.defaultThresholdDbm) { mutableFloatStateOf(s.defaultThresholdDbm.toFloat()) }
                SliderRow(tr("Seuil d'alerte par défaut", "Default alert threshold"), "${thr.toInt()} dBm", thr, -100f..-40f, 0, { thr = it.toInt().toFloat() }) {
                    save { it.copy(defaultThresholdDbm = thr.toInt()) }
                }
                var loss by remember(s.lossDelaySeconds) { mutableFloatStateOf(s.lossDelaySeconds.toFloat()) }
                SliderRow(tr("Délai de perte par défaut", "Default loss delay"), "${loss.toInt()} s", loss, 10f..600f, 0, { loss = (it / 10).toInt() * 10f }) {
                    save { it.copy(lossDelaySeconds = loss.toInt()) }
                }
            }
        }

        // --- Confidentialité -------------------------------------------------------------------------
        item {
            SectionCard(tr("Confidentialité", "Privacy")) {
                SwitchRow(tr("Alerte d'appareil inconnu", "Unknown device alert"),
                    tr("Prévient si un appareil Bluetooth inconnu semble vous suivre. Analyse locale uniquement.", "Warns if an unknown Bluetooth device seems to follow you. Local analysis only."),
                    s.unknownDeviceAlerts) { v -> save { it.copy(unknownDeviceAlerts = v) } }
                if (s.unknownDeviceAlerts) {
                    var follow by remember(s.trackerMinutes) { mutableFloatStateOf(s.trackerMinutes.toFloat()) }
                    SliderRow(tr("Alerter après", "Alert after"), "${follow.toInt()} min", follow, 10f..120f, 0, { follow = (it / 5).toInt() * 5f }) {
                        save { it.copy(trackerMinutes = follow.toInt()) }
                    }
                    var places by remember(s.trackerContexts) { mutableFloatStateOf(s.trackerContexts.toFloat()) }
                    SliderRow(tr("Et après des changements de lieu", "And after place changes"), "${places.toInt()}", places, 1f..6f, 4, { places = it }) {
                        save { it.copy(trackerContexts = places.toInt()) }
                    }
                }
                var days by remember(s.retentionDays) { mutableFloatStateOf(s.retentionDays.toFloat()) }
                SliderRow(tr("Conserver les mesures", "Keep readings"), tr("${days.toInt()} jours", "${days.toInt()} days"), days, 1f..365f, 0, { days = it }) {
                    save { it.copy(retentionDays = days.toInt()) }
                }
                TextButton(onClick = { eraseAsk = true }) { Text(tr("Supprimer toutes mes données", "Delete all my data"), color = MaterialTheme.colorScheme.error) }
            }
        }

        // --- Affichage -------------------------------------------------------------------------------
        item {
            SectionCard(tr("Affichage", "Display")) {
                ChoiceChips(listOf(ThemeMode.SYSTEM.name to tr("Auto", "Auto"), ThemeMode.LIGHT.name to tr("Clair", "Light"), ThemeMode.DARK.name to tr("Sombre", "Dark")), s.theme.name) { t ->
                    save { it.copy(theme = ThemeMode.valueOf(t)) }
                }
                ChoiceChips(listOf("auto" to tr("Langue du téléphone", "Phone language"), "fr" to "Français", "en" to "English"), s.language ?: "auto") { l ->
                    save { it.copy(language = l.takeIf { v -> v != "auto" }) }
                }
                SwitchRow(tr("Mode démo", "Demo mode"), tr("Signaux simulés pour découvrir l'application.", "Simulated signals to explore the app."), status.demo) { v -> act { graph.setDemo(v) } }
            }
        }

        // --- À propos --------------------------------------------------------------------------------
        item {
            SectionCard(tr("À propos", "About")) {
                KeyValue(tr("Version", "Version"), graph.platform.info.appVersion)
                NavRow(Icons.Outlined.Policy, tr("Politique de confidentialité", "Privacy policy")) { platform.openUrl("${platform.webBaseUrl}/privacy") }
                NavRow(Icons.Outlined.Description, tr("Conditions d'utilisation", "Terms of use")) { platform.openUrl("${platform.webBaseUrl}/terms") }
                NavRow(Icons.Outlined.PersonRemove, tr("Supprimer mon compte depuis le web", "Delete my account on the web")) { platform.openUrl("${platform.webBaseUrl}/delete-account") }
            }
        }
    }
}

@Composable
private fun syncLabel(s: SyncStatus?, now: Long): String = when (s) {
    is SyncStatus.Done -> tr("Synchronisé ", "Synced ") + rel(s.atMs, now)
    is SyncStatus.Running -> tr("Synchronisation…", "Syncing…")
    is SyncStatus.Failed -> tr("Échec de synchronisation, nouvel essai bientôt", "Sync failed, retrying soon")
    else -> tr("En attente de synchronisation", "Waiting to sync")
}

/** Connexion, création de compte, déconnexion et suppression (section 5.9). */
@Composable
fun AccountScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val platform = LocalPlatformUi.current
    val snackbar = LocalSnackbar.current
    val lang = LocalLang.current
    val act = rememberAction()
    val now = rememberNow(30_000)
    val appStatus by graph.status.collectAsState()
    val auth = graph.auth
    val state = auth?.state?.collectAsState()
    val sync = graph.sync?.status?.collectAsState()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var signOutAsk by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }

    fun social(p: SocialProvider) {
        if (auth == null) return
        val handled = platform.nativeSignIn(p) { msg -> act { snackbar.showSnackbar(msg) } }
        if (!handled) act { auth.signInWith(p) }
    }

    Screen(tr("Compte", "Account"), back = true) {
        if (auth == null) {
            item { Banner(tr("Aucun serveur configuré pour cette version.", "No server configured for this build.")) }
        } else when (val st = state?.value) {
            is AuthState.SignedIn -> {
                item {
                    SectionCard {
                        KeyValue(tr("E-mail", "E-mail"), st.account.email ?: "—")
                        KeyValue(tr("Connexion", "Sign-in"), st.account.providers.joinToString().ifEmpty { "email" })
                        KeyValue(tr("Synchronisation", "Sync"), if (appStatus.syncConsent) syncLabel(sync?.value, now) else tr("Désactivée", "Off"))
                        if (appStatus.syncConsent) SecondaryAction(tr("Synchroniser maintenant", "Sync now")) { act { graph.syncNow() } }
                        SocialProvider.entries.forEach { p ->
                            val key = p.name.lowercase()
                            val label = if (p == SocialProvider.APPLE) "Apple" else "Google"
                            if (key !in st.account.providers) TextButton(onClick = { act { auth.linkProvider(p) } }) { Text(tr("Associer $label", "Link $label")) }
                            else if (st.account.providers.size > 1) TextButton(onClick = { act { auth.unlinkProvider(key) } }) { Text(tr("Dissocier $label", "Unlink $label")) }
                        }
                    }
                }
                item {
                    SectionCard(tr("Synchronisation", "Sync")) {
                        Text(tr("Données envoyées à votre serveur si vous l'activez : noms et empreintes des appareils suivis (jamais leur adresse Bluetooth), règles d'alerte, journal, notes, résumés par minute du signal, mesures de ligne, réglages, liste de vos téléphones.",
                            "Sent to your server if you turn it on: names and fingerprints of tracked devices (never their Bluetooth address), alert rules, activity log, notes, per-minute signal summaries, line measurements, settings, your phone list."),
                            style = MaterialTheme.typography.bodySmall)
                        SwitchRow(tr("Synchroniser mes données", "Sync my data"), tr("Retirable à tout moment.", "You can turn it off at any time."), appStatus.syncConsent) { v ->
                            act { graph.setSyncConsent(v) }
                        }
                    }
                }
                item { SecondaryAction(tr("Se déconnecter", "Sign out")) { signOutAsk = true } }
                item {
                    TextButton(onClick = { deleteAsk = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Supprimer mon compte", "Delete my account"), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            else -> {
                item {
                    Text(tr("Un compte permet de retrouver vos appareils sur tous vos téléphones et d'utiliser les sentinelles.",
                        "An account syncs your devices across phones and enables sentinels."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (platform.isIos) {
                            PrimaryAction(tr("Continuer avec Apple", "Continue with Apple")) { social(SocialProvider.APPLE) }
                            SecondaryAction(tr("Continuer avec Google", "Continue with Google")) { social(SocialProvider.GOOGLE) }
                        } else {
                            PrimaryAction(tr("Continuer avec Google", "Continue with Google")) { social(SocialProvider.GOOGLE) }
                            SecondaryAction(tr("Continuer avec Apple", "Continue with Apple")) { social(SocialProvider.APPLE) }
                        }
                    }
                }
                item { Row(verticalAlignment = Alignment.CenterVertically) { HorizontalDivider(Modifier.weight(1f)); Text("  " + tr("ou", "or") + "  "); HorizontalDivider(Modifier.weight(1f)) } }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(email, { email = it.trim() }, label = { Text(tr("E-mail", "E-mail")) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(password, { password = it }, label = { Text(tr("Mot de passe", "Password")) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth())
                        val problems = if (creating) PasswordRules.problems(password) else emptyList()
                        if (creating && password.isNotEmpty()) problems.forEach {
                            Text("• " + it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        val valid = PasswordRules.isValidEmail(email) && password.isNotEmpty() && problems.isEmpty()
                        PrimaryAction(if (creating) tr("Créer mon compte", "Create my account") else tr("Se connecter", "Sign in"), enabled = valid && !busy) {
                            busy = true
                            act {
                                try {
                                    if (creating) {
                                        auth.signUpWithEmail(email, password)
                                        snackbar.showSnackbar(trIn(lang, "Vérifiez vos e-mails pour confirmer le compte.", "Check your e-mail to confirm the account."))
                                    } else auth.signInWithEmail(email, password)
                                } finally { busy = false }
                            }
                        }
                        Row {
                            TextButton(onClick = { creating = !creating }) {
                                Text(if (creating) tr("J'ai déjà un compte", "I already have an account") else tr("Créer un compte", "Create an account"))
                            }
                            if (!creating) TextButton(enabled = PasswordRules.isValidEmail(email), onClick = {
                                act {
                                    auth.sendMagicLink(email)
                                    snackbar.showSnackbar(trIn(lang, "Lien de connexion envoyé par e-mail", "Sign-in link sent by e-mail"))
                                }
                            }) { Text(tr("Recevoir un lien de connexion", "E-mail me a sign-in link")) }
                            if (!creating) TextButton(enabled = PasswordRules.isValidEmail(email), onClick = {
                                act { auth.sendPasswordReset(email); resetting = true }
                            }) { Text(tr("Mot de passe oublié", "Forgot password")) }
                        }
                    }
                }
            }
        }
    }

    if (resetting && auth != null) {
        var code by remember { mutableStateOf("") }
        var fresh by remember { mutableStateOf("") }
        val problems = PasswordRules.problems(fresh)
        AlertDialog(
            onDismissRequest = { resetting = false },
            title = { Text(tr("Nouveau mot de passe", "New password")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Saisissez le code envoyé à $email.", "Enter the code sent to $email."))
                    OutlinedTextField(code, { code = it.trim().take(10) }, label = { Text(tr("Code", "Code")) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(fresh, { fresh = it }, label = { Text(tr("Nouveau mot de passe", "New password")) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    if (fresh.isNotEmpty()) problems.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = code.length >= 6 && fresh.isNotEmpty() && problems.isEmpty(), onClick = {
                    act {
                        auth.resetPassword(email, code, fresh)
                        resetting = false
                        snackbar.showSnackbar(trIn(lang, "Mot de passe modifié.", "Password changed."))
                    }
                }) { Text(tr("Valider", "Confirm")) }
            },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text(tr("Annuler", "Cancel")) } },
        )
    }

    if (signOutAsk) AlertDialog(
        onDismissRequest = { signOutAsk = false },
        title = { Text(tr("Se déconnecter", "Sign out")) },
        text = { Text(tr("Garder les données sur ce téléphone ? Elles restent sur le serveur dans tous les cas.",
            "Keep the data on this phone? It stays on the server either way.")) },
        confirmButton = { TextButton(onClick = { signOutAsk = false; act { graph.signOut(wipe = false); nav.back() } }) { Text(tr("Garder", "Keep")) } },
        dismissButton = { TextButton(onClick = { signOutAsk = false; act { graph.signOut(wipe = true); nav.back() } }) {
            Text(tr("Effacer ce téléphone", "Erase this phone"), color = MaterialTheme.colorScheme.error)
        } },
    )

    if (deleteAsk) {
        var confirm by remember { mutableStateOf("") }
        val word = trIn(lang, "SUPPRIMER", "DELETE")
        AlertDialog(
            onDismissRequest = { deleteAsk = false },
            title = { Text(tr("Supprimer le compte ?", "Delete the account?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Toutes vos données seront effacées du serveur et de ce téléphone. C'est définitif.",
                        "All your data will be erased from the server and this phone. This cannot be undone."))
                    Text(tr("Compte Google : retirez aussi l'accès de SignalTrack sur myaccount.google.com/permissions.",
                        "Google account: also remove SignalTrack's access at myaccount.google.com/permissions."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(confirm, { confirm = it }, label = { Text(tr("Tapez $word", "Type $word")) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = confirm.trim().equals(word, ignoreCase = true), onClick = {
                    deleteAsk = false
                    act { graph.deleteAccount(); nav.back() }
                }) { Text(tr("Supprimer", "Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteAsk = false }) { Text(tr("Annuler", "Cancel")) } },
        )
    }
}

/** Sentinelles, pièces et calibration « je suis dans cette pièce » (sections 5.11 et 5.13). */
@Composable
fun SentinelScreen() {
    val graph = LocalGraph.current
    val platform = LocalPlatformUi.current
    val act = rememberAction()
    val now = rememberNow(30_000)
    val status by graph.status.collectAsState()
    val phones by graph.store.observeAppDevices().collectAsState(emptyList())
    val sentinelState = graph.sentinel?.state?.collectAsState()
    val userSettings by graph.store.observeSettings().collectAsState(UserSettings())
    val me = status.thisDevice
    var room by remember(me?.room) { mutableStateOf(me?.room ?: "") }
    var consentAsk by remember { mutableStateOf<DeviceRole?>(null) }
    var editing by remember { mutableStateOf<AppDeviceRecord?>(null) }

    Screen(tr("Sentinelles et pièces", "Sentinels & rooms"), back = true) {
        item {
            Text(tr("Une sentinelle est un téléphone ou une tablette qui reste à la maison, branché. Il surveille vos objets et prévient vos autres téléphones.",
                "A sentinel is a phone or tablet that stays home, plugged in. It watches your things and warns your other phones."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!graph.canSync()) item { Banner(tr("Connectez-vous avec le même compte et activez la synchronisation sur chaque téléphone.",
            "Sign in with the same account and turn on sync on each phone."), BannerTone.WARNING) }

        item {
            SectionCard(tr("Ce téléphone", "This phone")) {
                SwitchRow(tr("Services de sentinelle", "Sentinel services"),
                    tr("Autorise l'envoi du jeton de notification, du signal de présence et des événements. Nécessaire pour recevoir les alertes.",
                        "Allows sending the notification token, heartbeat and events. Required to receive alerts."),
                    status.sentinelConsent, enabled = graph.canSync()) { v -> act { graph.setSentinelConsent(v) } }
                SwitchRow(tr("Utiliser comme sentinelle", "Use as a sentinel"), checked = me?.role == DeviceRole.SENTINEL, enabled = graph.canSync()) { on ->
                    val role = if (on) DeviceRole.SENTINEL else DeviceRole.RECEIVER
                    if (on && !status.sentinelConsent) consentAsk = role else act { graph.setRole(role, room.ifBlank { null }) }
                }
                OutlinedTextField(room, { room = it.take(40) }, label = { Text(tr("Pièce (ex. Salon)", "Room (e.g. Living room)")) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { act { graph.setRole(me?.role ?: DeviceRole.RECEIVER, room.ifBlank { null }) } }) { Text(tr("Enregistrer la pièce", "Save room")) }
                if (me?.role == DeviceRole.SENTINEL) {
                    // F-SEN-06 : sans exemption, Android suspend la sentinelle.
                val perms by LocalPlatformUi.current.permissions.collectAsState()
                if (me?.role == DeviceRole.SENTINEL && !LocalPlatformUi.current.isIos && !perms.background) {
                    Text(tr("Autorisez SignalTrack à ignorer l'optimisation de batterie, et laissez le téléphone branché. Sur certaines marques, activez aussi le démarrage automatique.",
                        "Allow SignalTrack to ignore battery optimisation and keep the phone plugged in. On some brands, also enable auto-start."), style = MaterialTheme.typography.bodySmall)
                    val ui = LocalPlatformUi.current
                    TextButton(onClick = { ui.request(PermissionKind.BACKGROUND) }) { Text(tr("Ignorer l'optimisation de batterie", "Ignore battery optimisation")) }
                }
                Text(tr("Signal de présence toutes les", "Heartbeat every"), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(listOf("1", "2", "5", "10").map { it to "$it min" }, userSettings.heartbeatMinutes.toString()) { v ->
                        act { graph.repo.updateSettings { it.copy(heartbeatMinutes = v.toInt()) } }
                    }
                }
                Text(tr("Relancer une alerte non vue après", "Resend an unseen alert after"), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf("0" to tr("Jamais", "Never"), "5" to "5 min", "15" to "15 min", "30" to "30 min"), userSettings.ackRelaunchMinutes.toString()) { v ->
                    act { graph.repo.updateSettings { it.copy(ackRelaunchMinutes = v.toInt()) } }
                }
                SwitchRow(tr("Plage sans surveillance", "Quiet period"), tr("Les sentinelles n'envoient aucune alerte pendant cette plage.", "Sentinels send no alert during this period."),
                    checked = userSettings.suspendFromHour != null) { on ->
                    act { graph.repo.updateSettings { it.copy(suspendFromHour = if (on) 9 else null, suspendToHour = if (on) 17 else null) } }
                }
                userSettings.suspendFromHour?.let { from ->
                    val to = userSettings.suspendToHour ?: from
                    var a by remember(from) { mutableFloatStateOf(from.toFloat()) }
                    SliderRow(tr("Début", "From"), "${a.toInt()} h", a, 0f..23f, 22, { a = it }) { act { graph.repo.updateSettings { it.copy(suspendFromHour = a.toInt()) } } }
                    var b by remember(to) { mutableFloatStateOf(to.toFloat()) }
                    SliderRow(tr("Fin", "To"), "${b.toInt()} h", b, 0f..23f, 22, { b = it }) { act { graph.repo.updateSettings { it.copy(suspendToHour = b.toInt()) } } }
                }
                sentinelState?.value?.let { st ->
                    if (st.enabled) {
                        KeyValue(tr("Dernier signal envoyé", "Last heartbeat"), rel(st.lastHeartbeatMs, now))
                        if (st.pendingEvents > 0) KeyValue(tr("Alertes en attente d'envoi", "Alerts waiting to send"), st.pendingEvents.toString())
                        st.iosConditions?.missing()?.takeIf { it.isNotEmpty() }?.let { missing ->
                            Banner(tr("Sur iPhone, la sentinelle doit rester ouverte, branchée, écran allumé. Manque : ", "On iPhone the sentinel must stay open, plugged in, screen on. Missing: ") +
                                missing.joinToString(), BannerTone.WARNING)
                        }
                        if (!platform.isIos && !platform.permissions.value.background) Banner(
                            tr("Autorisez l'exécution en arrière-plan pour une surveillance continue.", "Allow background activity for continuous monitoring."),
                            BannerTone.WARNING, tr("Autoriser", "Allow"),
                        ) { platform.request(PermissionKind.BACKGROUND) }
                    }
                }
            }
        }

        item { Text(tr("Vos téléphones", "Your phones"), style = MaterialTheme.typography.titleMedium) }
        items(phones, key = { "phone-" + it.id }) { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name + if (p.id == me?.id) tr(" (celui-ci)", " (this one)") else "", modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = p }) { Text(tr("Renommer", "Rename")) }
                if (p.id != me?.id) TextButton(onClick = { act { graph.repo.removePhone(p) } }) { Text(tr("Retirer", "Remove"), color = MaterialTheme.colorScheme.error) }
            }
        }
        val sentinels = phones.filter { it.role == DeviceRole.SENTINEL }
        item { Text(tr("Vos sentinelles", "Your sentinels"), style = MaterialTheme.typography.titleMedium) }
        if (sentinels.isEmpty()) item {
            Text(tr("Aucune sentinelle pour l'instant.", "No sentinel yet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(sentinels, key = { it.id }) { p ->
            val st = graph.sentinel?.statusOf(p, now)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Sensors, null, tint = if (st == SentinelStatus.ONLINE) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(p.name + (p.room?.let { " · $it" } ?: ""))
                    Text(
                        when (st) {
                            SentinelStatus.ONLINE -> tr("En ligne", "Online")
                            SentinelStatus.OFFLINE -> tr("Hors ligne depuis ", "Offline since ") + rel(p.lastHeartbeatMs, now)
                            else -> tr("Jamais vue", "Never seen")
                        } + (p.batteryPercent?.let { " · $it %" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (sentinels.count { it.room != null } >= 2) item {
            SectionCard(tr("Améliorer la pièce détectée", "Improve room detection")) {
                Text(tr("Avec un objet suivi en main, placez-vous dans une pièce et indiquez-la : les sentinelles s'ajustent.",
                    "Holding a tracked item, stand in a room and pick it: sentinels adjust."), style = MaterialTheme.typography.bodySmall)
                val rooms = sentinels.mapNotNull { it.room }.distinct()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rooms.forEach { r ->
                        OutlinedButton(onClick = {
                            act {
                                val list = graph.store.observeSightings().first()
                                graph.rooms.calibrate(list, phones, r, graph.clock.nowMs()).forEach { (id, off) ->
                                    phones.firstOrNull { it.id == id }?.let { p -> graph.repo.setRoomOffset(p, off) }
                                }
                            }
                        }) { Text(r) }
                    }
                }
            }
        }
    }

    consentAsk?.let { role ->
        AlertDialog(
            onDismissRequest = { consentAsk = null },
            title = { Text(tr("Services de sentinelle", "Sentinel services")) },
            text = { Text(tr("Ce téléphone enverra au serveur son jeton de notification, un signal de présence (batterie, charge, version) et les événements de vos appareils suivis.",
                "This phone will send the server its notification token, a heartbeat (battery, charging, version) and events about your tracked devices.")) },
            confirmButton = { TextButton(onClick = { consentAsk = null; act { graph.setSentinelConsent(true); graph.setRole(role, room.ifBlank { null }) } }) { Text(tr("J'accepte", "I agree")) } },
            dismissButton = { TextButton(onClick = { consentAsk = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }
    editing?.let { p ->
        var name by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(tr("Renommer le téléphone", "Rename phone")) },
            text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { editing = null; act { graph.repo.renameThisDevice(p, name) } }) { Text(tr("Enregistrer", "Save")) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }
}

