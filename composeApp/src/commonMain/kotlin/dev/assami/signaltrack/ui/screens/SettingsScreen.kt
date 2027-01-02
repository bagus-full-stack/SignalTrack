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
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.runtime.LaunchedEffect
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
import dev.assami.signaltrack.core.rooms.CalibrationSample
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
import dev.assami.signaltrack.ui.components.Heading
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.NavRow
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SliderRow
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.UiStrings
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
    val s by remember { graph.store.observeSettings() }.collectAsState(UserSettings())
    val status by graph.status.collectAsState()
    val auth = graph.auth?.state?.collectAsState()
    val sync = graph.sync?.status?.collectAsState()
    val perms by platform.permissions.collectAsState()

    fun save(change: (UserSettings) -> UserSettings) = act { graph.repo.updateSettings(change) }
    var eraseAsk by remember { mutableStateOf(false) }
    if (eraseAsk) {
        AlertDialog(
            onDismissRequest = { eraseAsk = false },
            title = { Text(tr(UiStrings.deleteEverything)) },
            text = { Text(tr(UiStrings.trackedDevicesReadingsLogNotes)) },
            confirmButton = {
                TextButton(onClick = {
                    eraseAsk = false
                    act { graph.eraseAllData() }
                }) {
                    Text(
                        tr(UiStrings.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { eraseAsk = false }) { Text(tr(UiStrings.cancel)) } },
        )
    }

    Screen(tr(UiStrings.settings)) {
        // --- Compte ---------------------------------------------------------------------------
        item { Heading(tr("Apparence & Mesure", "Appearance & Measurement")) }
        item {
            SectionCard(tr(UiStrings.display)) {
                ChoiceChips(
                    listOf(
                        ThemeMode.SYSTEM.name to tr(UiStrings.auto),
                        ThemeMode.LIGHT.name to tr(UiStrings.light),
                        ThemeMode.DARK.name to tr(UiStrings.dark),
                    ),
                    s.theme.name,
                ) { t ->
                    save { it.copy(theme = ThemeMode.valueOf(t)) }
                }
                ChoiceChips(listOf("auto" to tr(UiStrings.phoneLanguage), "fr" to "Français", "en" to "English"), s.language ?: "auto") { l ->
                    save { it.copy(language = l.takeIf { v -> v != "auto" }) }
                }
                SwitchRow(tr(UiStrings.demoMode), tr(UiStrings.simulatedSignalsToExploreThe), status.demo) { v -> act { graph.setDemo(v) } }
            }
        }

        // --- À propos --------------------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.signalMeasurement)) {
                Text(tr(UiStrings.smoothing), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(FilterKind.MOVING_AVERAGE.name to tr(UiStrings.average), FilterKind.KALMAN.name to "Kalman"), s.filterKind.name) { k ->
                    save { it.copy(filterKind = FilterKind.valueOf(k)) }
                }
                var window by remember(s.filterWindow) { mutableFloatStateOf(s.filterWindow.toFloat()) }
                SliderRow(
                    tr(UiStrings.responsiveness),
                    if (window <= 5) {
                        tr(UiStrings.fast)
                    } else if (window <= 12) {
                        tr(UiStrings.balanced)
                    } else {
                        tr(UiStrings.steady)
                    },
                    window,
                    3f..20f,
                    16,
                    { window = it },
                ) { save { it.copy(filterWindow = window.toInt()) } }
                var gone by remember(s.outOfRangeSeconds) { mutableFloatStateOf(s.outOfRangeSeconds.toFloat()) }
                SliderRow(tr(UiStrings.outOfRangeAfter), "${gone.toInt()} s", gone, 10f..300f, 0, { gone = (it / 5).toInt() * 5f }) {
                    save { it.copy(outOfRangeSeconds = gone.toInt()) }
                }
                var near by remember(s.veryCloseOffset) { mutableFloatStateOf(s.veryCloseOffset.toFloat()) }
                SliderRow(tr(UiStrings.veryCloseThreshold), "+${near.toInt()} dB", near, 0f..20f, 0, { near = it.toInt().toFloat() }) {
                    save { it.copy(veryCloseOffset = near.toInt()) }
                }
                var close by remember(s.closeOffset) { mutableFloatStateOf(s.closeOffset.toFloat()) }
                SliderRow(tr(UiStrings.closeThreshold), "−${close.toInt()} dB", close, 3f..30f, 0, { close = it.toInt().toFloat() }) {
                    save { it.copy(closeOffset = close.toInt()) }
                }
                SwitchRow(tr(UiStrings.signalAsAPercentage), tr(UiStrings.insteadOfDbm), checked = s.signalInPercent) { v ->
                    save { it.copy(signalInPercent = v) }
                }
                var thr by remember(s.defaultThresholdDbm) { mutableFloatStateOf(s.defaultThresholdDbm.toFloat()) }
                SliderRow(tr(UiStrings.defaultAlertThreshold), "${thr.toInt()} dBm", thr, -100f..-40f, 0, { thr = it.toInt().toFloat() }) {
                    save { it.copy(defaultThresholdDbm = thr.toInt()) }
                }
                var low by remember(s.lowBatteryPercent) { mutableFloatStateOf(s.lowBatteryPercent.toFloat()) }
                SliderRow(tr(UiStrings.lowBatteryThreshold), "${low.toInt()} %", low, 5f..50f, 0, { low = it.toInt().toFloat() }) {
                    save { it.copy(lowBatteryPercent = low.toInt()) }
                }
                SwitchRow(tr(UiStrings.economyScan), tr(UiStrings.economyScanHelp), checked = s.economyScan) { v ->
                    save { it.copy(economyScan = v) }
                }
                var loss by remember(s.lossDelaySeconds) { mutableFloatStateOf(s.lossDelaySeconds.toFloat()) }
                SliderRow(tr(UiStrings.defaultLossDelay), "${loss.toInt()} s", loss, 10f..600f, 0, { loss = (it / 10).toInt() * 10f }) {
                    save { it.copy(lossDelaySeconds = loss.toInt()) }
                }
            }
        }

        // --- Qualité de connexion (F-NET-03) ---------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.connectionQuality)) {
                Text(tr(UiStrings.goodEveryValueMeetsThe), style = MaterialTheme.typography.bodySmall)

                @Composable
                fun row(
                    label: String,
                    value: Int,
                    unit: String,
                    range: ClosedFloatingPointRange<Float>,
                    apply: (UserSettings, Int) -> UserSettings,
                ) {
                    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
                    SliderRow(label, "${v.toInt()} $unit", v, range, 0, { v = it.toInt().toFloat() }) { save { apply(it, v.toInt()) } }
                }
                row(tr(UiStrings.goodLatencyUpTo), s.qualityGoodLatencyMs, "ms", 10f..150f) { a, v -> a.copy(qualityGoodLatencyMs = v) }
                row(tr(UiStrings.poorLatencyAbove), s.qualityPoorLatencyMs, "ms", 160f..1000f) { a, v -> a.copy(qualityPoorLatencyMs = v) }
                row(tr(UiStrings.goodLossUpTo), s.qualityGoodLossPct, "%", 0f..4f) { a, v -> a.copy(qualityGoodLossPct = v) }
                row(tr(UiStrings.poorLossAbove), s.qualityPoorLossPct, "%", 5f..50f) { a, v -> a.copy(qualityPoorLossPct = v) }
                if (!platform.isIos) {
                    row(tr(UiStrings.goodSignalFrom), s.qualityGoodRssi, "dBm", -70f..-40f) { a, v -> a.copy(qualityGoodRssi = v) }
                    row(tr(UiStrings.poorSignalBelow), s.qualityPoorRssi, "dBm", -95f..-71f) { a, v -> a.copy(qualityPoorRssi = v) }
                }
            }
        }

        // --- Confidentialité -------------------------------------------------------------------------
        item { Heading(tr("Fonctionnalités & Intégrations", "Features & Integrations")) }
        item {
            SectionCard(tr(UiStrings.account)) {
                when (val a = auth?.value) {
                    null -> {
                        Text(tr(UiStrings.localModeNoServerConfigured))
                    }

                    is AuthState.SignedIn -> {
                        NavRow(
                            Icons.Outlined.AccountCircle,
                            a.account.email ?: tr(UiStrings.signedIn),
                            if (status.syncConsent) syncLabel(sync?.value, now) else tr(UiStrings.syncIsOff),
                        ) { nav.go(Route.Account) }
                    }

                    else -> {
                        NavRow(
                            Icons.Outlined.AccountCircle,
                            tr(UiStrings.signIn),
                            tr(UiStrings.optionalSyncsYourDevicesAnd),
                        ) { nav.go(Route.Account) }
                    }
                }
            }
        }

        // --- Ce téléphone -----------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.thisPhone)) {
                val d = status.thisDevice
                Text(tr(UiStrings.role), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(
                    listOf(DeviceRole.RECEIVER.name to tr(UiStrings.myPhone), DeviceRole.SENTINEL.name to tr(UiStrings.sentinel)),
                    (d?.role ?: DeviceRole.RECEIVER).name,
                ) { r ->
                    if (r == DeviceRole.SENTINEL.name && !graph.canSentinel()) {
                        nav.go(Route.Sentinels)
                    } else {
                        act {
                            graph.setRole(
                                DeviceRole.valueOf(r),
                                d?.room,
                            )
                        }
                    }
                }
                Text(
                    if (d?.role == DeviceRole.SENTINEL) {
                        tr(UiStrings.thisPhoneStaysHomeAnd)
                    } else {
                        tr(UiStrings.youReceiveAlertsFromYour)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NavRow(Icons.Outlined.Sensors, tr(UiStrings.sentinelsRooms), tr(UiStrings.whereYourThingsAreAt)) {
                    nav.go(Route.Sentinels)
                }
            }
        }

        // --- Notifications -----------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.notifications)) {
                if (!perms.notifications) {
                    Banner(tr(UiStrings.notificationsAreOff), BannerTone.WARNING, tr(UiStrings.turnOn)) {
                        platform.request(PermissionKind.NOTIFICATIONS)
                    }
                }
                SwitchRow(
                    tr(UiStrings.discreetNotifications),
                    tr(UiStrings.hidesDeviceNamesOnThe),
                    s.discreetNotifications,
                ) { v -> save { it.copy(discreetNotifications = v) } }
                SwitchRow(
                    tr(UiStrings.quietHours),
                    tr(UiStrings.silentAlertsAtNightStill),
                    s.quietHours != null,
                ) { v -> save { it.copy(quietHours = if (v) QuietHours(22 * 60, 7 * 60) else null) } }
                s.quietHours?.let { q ->
                    var start by remember(q) { mutableFloatStateOf(q.startMinute / 60f) }
                    var end by remember(q) { mutableFloatStateOf(q.endMinute / 60f) }
                    SliderRow(
                        tr(UiStrings.start2),
                        "${start.toInt()} h",
                        start,
                        0f..23f,
                        22,
                        { start = it },
                    ) { save { it.copy(quietHours = QuietHours(start.toInt() * 60, end.toInt() * 60)) } }
                    SliderRow(
                        tr(UiStrings.end),
                        "${end.toInt()} h",
                        end,
                        0f..23f,
                        22,
                        { end = it },
                    ) { save { it.copy(quietHours = QuietHours(start.toInt() * 60, end.toInt() * 60)) } }
                }
                if (graph.hasBackend) {
                    SwitchRow(
                        tr(UiStrings.backupEMail),
                        tr(UiStrings.ifASentinelAlertIsn),
                        s.emailFallback,
                    ) { v -> save { it.copy(emailFallback = v) } }
                }
            }
        }

        // --- Signal ----------------------------------------------------------------------------
        item {
            SectionCard(tr("Espaces professionnels", "Professional tools")) {
                NavRow(Icons.Outlined.Folder, tr("Projets et campagnes", "Projects and campaigns")) { nav.go(Route.Projects) }
                NavRow(Icons.Outlined.Dashboard, tr("Tableau de bord professionnel", "Professional dashboard")) { nav.go(Route.Dashboard) }
                NavRow(Icons.Outlined.Api, tr("API locale", "Local API")) { nav.go(Route.Api) }
            }
        }
        item { Heading(tr("Système & Données", "System & Data")) }
        item {
            SectionCard(tr(UiStrings.privacy)) {
                SwitchRow(
                    tr(UiStrings.unknownDeviceAlert),
                    tr(UiStrings.warnsIfAnUnknownBluetooth),
                    s.unknownDeviceAlerts,
                ) { v -> save { it.copy(unknownDeviceAlerts = v) } }
                Text(tr(UiStrings.limitsADeviceThatChanges), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.unknownDeviceAlerts) {
                    var follow by remember(s.trackerMinutes) { mutableFloatStateOf(s.trackerMinutes.toFloat()) }
                    SliderRow(tr(UiStrings.alertAfter), "${follow.toInt()} min", follow, 10f..120f, 0, { follow = (it / 5).toInt() * 5f }) {
                        save { it.copy(trackerMinutes = follow.toInt()) }
                    }
                    var places by remember(s.trackerContexts) { mutableFloatStateOf(s.trackerContexts.toFloat()) }
                    SliderRow(tr(UiStrings.andAfterPlaceChanges), "${places.toInt()}", places, 1f..6f, 4, { places = it }) {
                        save { it.copy(trackerContexts = places.toInt()) }
                    }
                }
                var days by remember(s.retentionDays) { mutableFloatStateOf(s.retentionDays.toFloat()) }
                SliderRow(tr(UiStrings.keepReadings), tr(UiStrings.days(days.toInt())), days, 1f..365f, 0, { days = it }) {
                    save { it.copy(retentionDays = days.toInt()) }
                }
                TextButton(onClick = { eraseAsk = true }) { Text(tr(UiStrings.deleteAllMyData), color = MaterialTheme.colorScheme.error) }
            }
        }

        // --- Affichage -------------------------------------------------------------------------------
        item {
            SectionCard(tr(UiStrings.about)) {
                KeyValue(tr(UiStrings.version), graph.platform.info.appVersion)
                NavRow(Icons.Outlined.Info, tr(UiStrings.diagnostics)) { nav.go(Route.Diagnostic) }
                NavRow(Icons.Outlined.Policy, tr(UiStrings.privacyPolicy)) { platform.openUrl("${platform.webBaseUrl}/privacy") }
                NavRow(Icons.Outlined.Description, tr(UiStrings.termsOfUse)) { platform.openUrl("${platform.webBaseUrl}/terms") }
                NavRow(Icons.Outlined.Description, tr(UiStrings.openSourceLicences)) { platform.openUrl("${platform.webBaseUrl}/licenses") }
                NavRow(Icons.Outlined.PersonRemove, tr(UiStrings.deleteMyAccountOnThe)) { platform.openUrl("${platform.webBaseUrl}/delete-account") }
            }
        }
    }
}

@Composable
private fun syncLabel(
    s: SyncStatus?,
    now: Long,
): String =
    when (s) {
        is SyncStatus.Done -> tr(UiStrings.synced) + rel(s.atMs, now)
        is SyncStatus.Running -> tr(UiStrings.syncing)
        is SyncStatus.Failed -> tr(UiStrings.syncFailedRetryingSoon)
        else -> tr(UiStrings.waitingToSync)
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

    Screen(tr(UiStrings.account), back = true) {
        if (auth == null) {
            item { Banner(tr(UiStrings.noServerConfiguredForThis)) }
        } else {
            when (val st = state?.value) {
                is AuthState.SignedIn -> {
                    item {
                        SectionCard {
                            KeyValue(tr(UiStrings.eMail), st.account.email ?: "—")
                            KeyValue(
                                tr(UiStrings.signIn2),
                                st.account.providers
                                    .joinToString()
                                    .ifEmpty { "email" },
                            )
                            KeyValue(tr(UiStrings.sync), if (appStatus.syncConsent) syncLabel(sync?.value, now) else tr(UiStrings.off))
                            if (appStatus.syncConsent) SecondaryAction(tr(UiStrings.syncNow)) { act { graph.syncNow() } }
                            SocialProvider.entries.forEach { p ->
                                val key = p.name.lowercase()
                                val label = if (p == SocialProvider.APPLE) "Apple" else "Google"
                                if (key !in st.account.providers) {
                                    TextButton(onClick = { act { auth.linkProvider(p) } }) { Text(tr(UiStrings.link(label))) }
                                } else if (st.account.providers.size > 1) {
                                    TextButton(onClick = { act { auth.unlinkProvider(key) } }) {
                                        Text(tr(UiStrings.unlink(label)))
                                    }
                                }
                            }
                        }
                    }
                    item {
                        SectionCard(tr(UiStrings.sync)) {
                            Text(
                                tr(UiStrings.sentToYourServerIf),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            SwitchRow(tr(UiStrings.syncMyData), tr(UiStrings.youCanTurnItOff), appStatus.syncConsent) { v ->
                                act { graph.setSyncConsent(v) }
                            }
                        }
                    }
                    item { SecondaryAction(tr(UiStrings.signOut)) { signOutAsk = true } }
                    item {
                        TextButton(onClick = { deleteAsk = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(tr(UiStrings.deleteMyAccount), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                else -> {
                    item {
                        Text(tr(UiStrings.anAccountSyncsYourDevices), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (platform.isIos) {
                                PrimaryAction(tr(UiStrings.continueWithApple)) { social(SocialProvider.APPLE) }
                                SecondaryAction(tr(UiStrings.continueWithGoogle)) { social(SocialProvider.GOOGLE) }
                            } else {
                                PrimaryAction(tr(UiStrings.continueWithGoogle)) { social(SocialProvider.GOOGLE) }
                                SecondaryAction(tr(UiStrings.continueWithApple)) { social(SocialProvider.APPLE) }
                            }
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            HorizontalDivider(Modifier.weight(1f))
                            Text(
                                "  " + tr(UiStrings.or) +
                                    "  ",
                            )
                            HorizontalDivider(Modifier.weight(1f))
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                email,
                                { email = it.trim() },
                                label = { Text(tr(UiStrings.eMail)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                password,
                                { password = it },
                                label = { Text(tr(UiStrings.password)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val problems = if (creating) PasswordRules.problems(password) else emptyList()
                            if (creating && password.isNotEmpty()) {
                                problems.forEach {
                                    Text("• " + it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            val valid = PasswordRules.isValidEmail(email) && password.isNotEmpty() && problems.isEmpty()
                            PrimaryAction(if (creating) tr(UiStrings.createMyAccount) else tr(UiStrings.signIn), enabled = valid && !busy) {
                                busy = true
                                act {
                                    try {
                                        if (creating) {
                                            auth.signUpWithEmail(email, password)
                                            snackbar.showSnackbar(trIn(lang, UiStrings.checkYourEMailTo))
                                        } else {
                                            auth.signInWithEmail(email, password)
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                            Row {
                                TextButton(onClick = { creating = !creating }) {
                                    Text(if (creating) tr(UiStrings.iAlreadyHaveAnAccount) else tr(UiStrings.createAnAccount))
                                }
                                if (!creating) {
                                    TextButton(enabled = PasswordRules.isValidEmail(email), onClick = {
                                        act {
                                            auth.sendMagicLink(email)
                                            snackbar.showSnackbar(trIn(lang, UiStrings.signInLinkSentBy))
                                        }
                                    }) { Text(tr(UiStrings.eMailMeASign)) }
                                }
                                if (!creating) {
                                    TextButton(enabled = PasswordRules.isValidEmail(email), onClick = {
                                        act {
                                            auth.sendPasswordReset(email)
                                            resetting = true
                                        }
                                    }) { Text(tr(UiStrings.forgotPassword)) }
                                }
                            }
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
            title = { Text(tr(UiStrings.newPassword)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(UiStrings.enterTheCodeSentTo(email)))
                    OutlinedTextField(
                        code,
                        { code = it.trim().take(10) },
                        label = { Text(tr(UiStrings.code)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        fresh,
                        { fresh = it },
                        label = { Text(tr(UiStrings.newPassword)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    if (fresh.isNotEmpty()) {
                        problems.forEach {
                            Text(
                                "• " + it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = code.length >= 6 && fresh.isNotEmpty() && problems.isEmpty(), onClick = {
                    act {
                        auth.resetPassword(email, code, fresh)
                        resetting = false
                        snackbar.showSnackbar(trIn(lang, UiStrings.passwordChanged))
                    }
                }) { Text(tr(UiStrings.confirm)) }
            },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text(tr(UiStrings.cancel)) } },
        )
    }

    if (signOutAsk) {
        AlertDialog(
            onDismissRequest = { signOutAsk = false },
            title = { Text(tr(UiStrings.signOut)) },
            text = { Text(tr(UiStrings.keepTheDataOnThis)) },
            confirmButton = {
                TextButton(onClick = {
                    signOutAsk = false
                    act {
                        graph.signOut(wipe = false)
                        nav.back()
                    }
                }) { Text(tr(UiStrings.keep)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    signOutAsk = false
                    act {
                        graph.signOut(wipe = true)
                        nav.back()
                    }
                }) {
                    Text(tr(UiStrings.eraseThisPhone), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }

    if (deleteAsk) {
        var confirm by remember { mutableStateOf("") }
        val word = trIn(lang, UiStrings.delete2)
        AlertDialog(
            onDismissRequest = { deleteAsk = false },
            title = { Text(tr(UiStrings.deleteTheAccount)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(UiStrings.allYourDataWillBe))
                    Text(tr(UiStrings.loginDeletedUnlessShared), style = MaterialTheme.typography.bodySmall)
                    Text(tr(UiStrings.googleAccountAlsoRemoveSignaltrack), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(confirm, { confirm = it }, label = { Text(tr(UiStrings.type(word))) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = confirm.trim().equals(word, ignoreCase = true), onClick = {
                    deleteAsk = false
                    act {
                        platform.prepareAccountDeletion()
                        graph.deleteAccount()
                        nav.back()
                    }
                }) { Text(tr(UiStrings.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteAsk = false }) { Text(tr(UiStrings.cancel)) } },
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
    val phones by remember { graph.store.observeAppDevices() }.collectAsState(emptyList())
    val sentinelState = graph.sentinel?.state?.collectAsState()
    val userSettings by remember { graph.store.observeSettings() }.collectAsState(UserSettings())
    val me = status.thisDevice
    var room by remember(me?.room) { mutableStateOf(me?.room ?: "") }
    var consentAsk by remember { mutableStateOf<DeviceRole?>(null) }
    var editing by remember { mutableStateOf<AppDeviceRecord?>(null) }

    Screen(tr(UiStrings.sentinelsRooms), back = true) {
        item {
            Text(
                tr(UiStrings.aSentinelIsAPhone),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!graph.canSync()) item { Banner(tr(UiStrings.signInWithTheSame), BannerTone.WARNING) }

        item {
            SectionCard(tr(UiStrings.thisPhone)) {
                SwitchRow(
                    tr(UiStrings.sentinelServices),
                    tr(UiStrings.allowsSendingTheNotificationToken),
                    status.sentinelConsent,
                    enabled = graph.canSync(),
                ) { v -> act { graph.setSentinelConsent(v) } }
                SwitchRow(tr(UiStrings.useAsASentinel), checked = me?.role == DeviceRole.SENTINEL, enabled = graph.canSync()) { on ->
                    val role = if (on) DeviceRole.SENTINEL else DeviceRole.RECEIVER
                    if (on && !status.sentinelConsent) consentAsk = role else act { graph.setRole(role, room.ifBlank { null }) }
                }
                OutlinedTextField(
                    room,
                    { room = it.take(40) },
                    label = { Text(tr(UiStrings.roomEGLivingRoom)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { act { graph.setRole(me?.role ?: DeviceRole.RECEIVER, room.ifBlank { null }) } }) { Text(tr(UiStrings.saveRoom)) }
                if (me?.role == DeviceRole.SENTINEL) {
                    // F-SEN-06 : sans exemption, Android suspend la sentinelle.
                    val perms by LocalPlatformUi.current.permissions.collectAsState()
                    if (me?.role == DeviceRole.SENTINEL && !LocalPlatformUi.current.isIos && !perms.background) {
                        Text(tr(UiStrings.allowSignaltrackToIgnoreBattery), style = MaterialTheme.typography.bodySmall)
                        val ui = LocalPlatformUi.current
                        TextButton(onClick = { ui.request(PermissionKind.BACKGROUND) }) { Text(tr(UiStrings.ignoreBatteryOptimisation)) }
                    }
                    Text(tr(UiStrings.heartbeatEvery), style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(listOf("1", "2", "5", "10").map { it to "$it min" }, userSettings.heartbeatMinutes.toString()) { v ->
                        act { graph.repo.updateSettings { it.copy(heartbeatMinutes = v.toInt()) } }
                    }
                }
                Text(tr(UiStrings.resendAnUnseenAlertAfter), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(
                    listOf("0" to tr(UiStrings.never), "5" to "5 min", "15" to "15 min", "30" to "30 min"),
                    userSettings.ackRelaunchMinutes.toString(),
                ) { v ->
                    act { graph.repo.updateSettings { it.copy(ackRelaunchMinutes = v.toInt()) } }
                }
                SwitchRow(
                    tr(UiStrings.quietPeriod),
                    tr(UiStrings.sentinelsSendNoAlertDuring),
                    checked = userSettings.suspendFromHour != null,
                ) { on ->
                    act { graph.repo.updateSettings { it.copy(suspendFromHour = if (on) 9 else null, suspendToHour = if (on) 17 else null) } }
                }
                userSettings.suspendFromHour?.let { from ->
                    val to = userSettings.suspendToHour ?: from
                    var a by remember(from) { mutableFloatStateOf(from.toFloat()) }
                    SliderRow(
                        tr(UiStrings.from),
                        "${a.toInt()} h",
                        a,
                        0f..23f,
                        22,
                        { a = it },
                    ) { act { graph.repo.updateSettings { it.copy(suspendFromHour = a.toInt()) } } }
                    var b by remember(to) { mutableFloatStateOf(to.toFloat()) }
                    SliderRow(
                        tr(UiStrings.to),
                        "${b.toInt()} h",
                        b,
                        0f..23f,
                        22,
                        { b = it },
                    ) { act { graph.repo.updateSettings { it.copy(suspendToHour = b.toInt()) } } }
                }
                sentinelState?.value?.let { st ->
                    if (st.enabled) {
                        KeyValue(tr(UiStrings.lastHeartbeat), rel(st.lastHeartbeatMs, now))
                        if (st.pendingEvents > 0) KeyValue(tr(UiStrings.alertsWaitingToSend), st.pendingEvents.toString())
                        st.iosConditions?.missing()?.takeIf { it.isNotEmpty() }?.let { missing ->
                            Banner(
                                tr(UiStrings.onIphoneTheSentinelMust) +
                                    missing.joinToString(),
                                BannerTone.WARNING,
                            )
                        }
                        if (!platform.isIos && !platform.permissions.value.background) {
                            Banner(
                                tr(UiStrings.allowBackgroundActivityForContinuous),
                                BannerTone.WARNING,
                                tr(UiStrings.allow),
                            ) { platform.request(PermissionKind.BACKGROUND) }
                        }
                    }
                }
            }
        }

        item { Text(tr(UiStrings.yourPhones), style = MaterialTheme.typography.titleMedium) }
        items(phones, key = { "phone-" + it.id }) { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name + if (p.id == me?.id) tr(UiStrings.thisOne) else "", modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = p }) { Text(tr(UiStrings.rename)) }
                if (p.id != me?.id) {
                    TextButton(onClick = { act { graph.repo.removePhone(p) } }) {
                        Text(
                            tr(UiStrings.remove),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        val sentinels = phones.filter { it.role == DeviceRole.SENTINEL }
        item { Text(tr(UiStrings.yourSentinels), style = MaterialTheme.typography.titleMedium) }
        if (sentinels.isEmpty()) {
            item {
                Text(tr(UiStrings.noSentinelYet), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(sentinels, key = { it.id }) { p ->
            val st = graph.sentinel?.statusOf(p, now)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Sensors,
                    null,
                    tint = if (st == SentinelStatus.ONLINE) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(p.name + (p.room?.let { " · $it" } ?: ""))
                    Text(
                        when (st) {
                            SentinelStatus.ONLINE -> tr(UiStrings.online)
                            SentinelStatus.OFFLINE -> tr(UiStrings.offlineSince) + rel(p.lastHeartbeatMs, now)
                            else -> tr(UiStrings.neverSeen2)
                        } + (p.batteryPercent?.let { " · $it %" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (sentinels.count { it.room != null } >= 2) {
            item {
                SectionCard(tr(UiStrings.improveRoomDetection)) {
                    Text(tr(UiStrings.holdingATrackedItemStand), style = MaterialTheme.typography.bodySmall)
                    val rooms = sentinels.mapNotNull { it.room }.distinct()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rooms.forEach { r ->
                            OutlinedButton(onClick = {
                                act {
                                    val list = graph.store.observeSightings().first()
                                    val result = graph.rooms.calibrate(list, phones, r, graph.clock.nowMs(), userSettings.roomMarginDb)
                                    if (result != null) {
                                        result.first.forEach { (id, off) -> phones.firstOrNull { it.id == id }?.let { p -> graph.repo.setRoomOffset(p, off) } }
                                        graph.addCalibrationSample(result.second)
                                    }
                                }
                            }) { Text(r) }
                        }
                    }
                    // F-ROM-03 : seuil réglable.
                    var margin by remember(userSettings.roomMarginDb) { mutableFloatStateOf(userSettings.roomMarginDb.toFloat()) }
                    SliderRow(tr(UiStrings.minimumGapBetweenRooms), "${margin.toInt()} dB", margin, 3f..15f, 0, { margin = it.toInt().toFloat() }) {
                        act { graph.repo.updateSettings { it.copy(roomMarginDb = margin.toInt()) } }
                    }
                    // F-ROM-04 : précision sur les mêmes relevés, avant et après étalonnage.
                    var accuracy by remember { mutableStateOf<Pair<Int, Pair<Int, Int>>?>(null) }
                    LaunchedEffect(phones, userSettings.roomMarginDb) {
                        val samples = graph.calibrationSamples()
                        val offsets = phones.associate { it.id to it.roomOffsetDb }
                        accuracy =
                            if (samples.isEmpty()) {
                                null
                            } else {
                                samples.size to CalibrationSample.accuracy(samples, offsets, userSettings.roomMarginDb.toDouble())
                            }
                    }
                    accuracy?.let { (n, hits) ->
                        Text(tr(UiStrings.accuracyBeforeAfter(n, hits.first, hits.second)), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    consentAsk?.let { role ->
        AlertDialog(
            onDismissRequest = { consentAsk = null },
            title = { Text(tr(UiStrings.sentinelServices)) },
            text = { Text(tr(UiStrings.thisPhoneWillSendThe)) },
            confirmButton = {
                TextButton(onClick = {
                    consentAsk = null
                    act {
                        graph.setSentinelConsent(true)
                        graph.setRole(
                            role,
                            room.ifBlank { null },
                        )
                    }
                }) { Text(tr(UiStrings.iAgree)) }
            },
            dismissButton = { TextButton(onClick = { consentAsk = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }
    editing?.let { p ->
        var name by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(tr(UiStrings.renamePhone)) },
            text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    editing = null
                    act { graph.repo.renameThisDevice(p, name) }
                }) { Text(tr(UiStrings.save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }
}
