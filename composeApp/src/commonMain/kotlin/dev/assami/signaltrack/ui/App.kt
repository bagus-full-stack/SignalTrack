package dev.assami.signaltrack.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.shared.AppGraph
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.ui.components.CappedFont
import dev.assami.signaltrack.ui.i18n.Lang
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.screens.AccountScreen
import dev.assami.signaltrack.ui.screens.ActivityScreen
import dev.assami.signaltrack.ui.screens.AnalyzerScreen
import dev.assami.signaltrack.ui.screens.AnomaliesScreen
import dev.assami.signaltrack.ui.screens.ApiScreen
import dev.assami.signaltrack.ui.screens.BuildingScreen
import dev.assami.signaltrack.ui.screens.CompareScreen
import dev.assami.signaltrack.ui.screens.DashboardScreen
import dev.assami.signaltrack.ui.screens.DeviceDetailScreen
import dev.assami.signaltrack.ui.screens.DevicesScreen
import dev.assami.signaltrack.ui.screens.DiagnosticScreen
import dev.assami.signaltrack.ui.screens.GattScreen
import dev.assami.signaltrack.ui.screens.HeatmapScreen
import dev.assami.signaltrack.ui.screens.InternetCheckScreen
import dev.assami.signaltrack.ui.screens.InventoryScreen
import dev.assami.signaltrack.ui.screens.LabScreen
import dev.assami.signaltrack.ui.screens.LineReportScreen
import dev.assami.signaltrack.ui.screens.OnboardingScreen
import dev.assami.signaltrack.ui.screens.OverlayScreen
import dev.assami.signaltrack.ui.screens.ProjectsScreen
import dev.assami.signaltrack.ui.screens.ScanScreen
import dev.assami.signaltrack.ui.screens.SentinelScreen
import dev.assami.signaltrack.ui.screens.SettingsScreen
import dev.assami.signaltrack.ui.screens.WifiScreen
import dev.assami.signaltrack.ui.theme.SignalTheme
import kotlinx.coroutines.launch

enum class Tab { DEVICES, ACTIVITY, WIFI, SETTINGS }

sealed class Route {
    data class Tabs(
        val tab: Tab,
    ) : Route()

    data class Scan(
        val radar: Boolean = false,
    ) : Route()

    data class Device(
        val id: String,
        val radar: Boolean = false,
    ) : Route()

    data class Compare(
        val deviceId: String,
    ) : Route()

    data object Account : Route()

    data object Sentinels : Route()

    data object LineReport : Route()

    data object Overlay : Route()

    data object Heatmap : Route()

    data object Diagnostic : Route()

    data class Analyzer(
        val deviceId: String,
    ) : Route()

    data class Gatt(
        val deviceId: String,
    ) : Route()

    data object Lab : Route()

    data object Inventory : Route()

    data object InternetCheck : Route()

    data object Building : Route()

    data object AnomalyList : Route()

    data object Projects : Route()

    data object Dashboard : Route()

    data object Api : Route()
}

/** Navigation simple par pile : chaque écran sait revenir en arrière, aucune bibliothèque requise. */
class Navigator(
    start: Route,
) {
    val stack = mutableStateListOf(start)
    val current: Route get() = stack.last()

    fun go(route: Route) {
        stack.add(route)
    }

    fun back(): Boolean =
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            true
        } else {
            false
        }

    fun tab(tab: Tab) {
        stack.clear()
        stack.add(Route.Tabs(tab))
    }
}

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("AppGraph non fourni") }
val LocalNav = staticCompositionLocalOf<Navigator> { error("Navigator non fourni") }
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("Snackbar non fourni") }

@Composable
fun App(
    graph: AppGraph,
    platform: PlatformUi,
    systemLanguage: String,
    deepLinkDeviceId: String? = null,
) {
    val settings by remember { graph.store.observeSettings() }.collectAsState(UserSettings())
    val status by graph.status.collectAsState()
    val lang =
        when (settings.language ?: systemLanguage.take(2)) {
            "en" -> Lang.EN
            else -> Lang.FR
        }
    val nav = remember { Navigator(Route.Tabs(Tab.DEVICES)) }
    val snackbar = remember { SnackbarHostState() }

    remember(deepLinkDeviceId) {
        deepLinkDeviceId?.let { nav.go(Route.Device(it.removePrefix("radar:"), it.startsWith("radar:"))) }
        0
    }

    CompositionLocalProvider(
        LocalLang provides lang,
        dev.assami.signaltrack.ui.components.LocalSignalPercent provides settings.signalInPercent,
        LocalGraph provides graph,
        LocalNav provides nav,
        LocalPlatformUi provides platform,
        LocalSnackbar provides snackbar,
    ) {
        SignalTheme(settings.theme) {
            when {
                !status.ready -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                !status.onboardingDone -> OnboardingScreen()
                else -> MainScaffold(nav, snackbar)
            }
            if (status.updateRequired) UpdateRequiredDialog()
        }
    }
}

@Composable
private fun MainScaffold(
    nav: Navigator,
    snackbar: SnackbarHostState,
) {
    val current = nav.current
    PlatformBackHandler(enabled = nav.stack.size > 1) { nav.back() }
    val tab = (current as? Route.Tabs)?.tab
    val wide =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width
                .toDp()
        } >= 600.dp
    val tabs =
        listOf(
            Triple(Tab.DEVICES, Icons.Outlined.Bluetooth, tr(UiStrings.devices)),
            Triple(Tab.ACTIVITY, Icons.Outlined.ShowChart, tr(UiStrings.activity)),
            Triple(Tab.WIFI, Icons.Outlined.Wifi, tr(UiStrings.wiFi)),
            Triple(Tab.SETTINGS, Icons.Outlined.Settings, tr(UiStrings.settings)),
        )
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (wide && tab != null) {
            CappedFont {
                NavigationRail {
                    tabs.forEach { (t, icon, label) ->
                        NavigationRailItem(
                            selected = t == tab,
                            onClick = { nav.tab(t) },
                            icon = { Icon(icon, null) },
                            label = { Text(label) },
                            colors = NavigationRailItemDefaults.colors(selectedTextColor = MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!wide && tab != null) {
                    CappedFont {
                        NavigationBar {
                            tabs.forEach { (t, icon, label) -> TabItem(t, tab, icon, label) { nav.tab(it) } }
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 640.dp)) {
                    AnimatedContent(current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "route") { route ->
                        when (route) {
                            is Route.Tabs -> {
                                when (route.tab) {
                                    Tab.DEVICES -> DevicesScreen()
                                    Tab.WIFI -> WifiScreen()
                                    Tab.ACTIVITY -> ActivityScreen()
                                    Tab.SETTINGS -> SettingsScreen()
                                }
                            }

                            is Route.Scan -> {
                                ScanScreen(route.radar)
                            }

                            is Route.Device -> {
                                DeviceDetailScreen(route.id, route.radar)
                            }

                            is Route.Compare -> {
                                CompareScreen(route.deviceId)
                            }

                            Route.Account -> {
                                AccountScreen()
                            }

                            Route.Sentinels -> {
                                SentinelScreen()
                            }

                            Route.LineReport -> {
                                LineReportScreen()
                            }

                            Route.Overlay -> {
                                OverlayScreen()
                            }

                            Route.Heatmap -> {
                                HeatmapScreen()
                            }

                            Route.Diagnostic -> {
                                DiagnosticScreen()
                            }

                            is Route.Analyzer -> {
                                AnalyzerScreen(route.deviceId)
                            }

                            is Route.Gatt -> {
                                GattScreen(route.deviceId)
                            }

                            Route.Lab -> {
                                LabScreen()
                            }

                            Route.Inventory -> {
                                InventoryScreen()
                            }

                            Route.InternetCheck -> {
                                InternetCheckScreen()
                            }

                            Route.Building -> {
                                BuildingScreen()
                            }

                            Route.AnomalyList -> {
                                AnomaliesScreen()
                            }

                            Route.Projects -> {
                                ProjectsScreen()
                            }

                            Route.Dashboard -> {
                                DashboardScreen()
                            }

                            Route.Api -> {
                                ApiScreen()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItem(
    tab: Tab,
    selected: Tab,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onSelect: (Tab) -> Unit,
) {
    NavigationBarItem(
        selected = tab == selected,
        onClick = { onSelect(tab) },
        icon = { Icon(icon, null) },
        label = { Text(label) },
        colors =
            androidx.compose.material3.NavigationBarItemDefaults
                .colors(selectedTextColor = androidx.compose.material3.MaterialTheme.colorScheme.primary),
    )
}

@Composable
private fun UpdateRequiredDialog() {
    val platform = LocalPlatformUi.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text(tr(UiStrings.updateRequired)) },
        text = { Text(tr(UiStrings.thisVersionIsNoLonger)) },
        confirmButton = {
            TextButton(onClick = {
                platform.openUrl(if (platform.isIos) "itms-apps://apps.apple.com/app/id0" else "market://details?id=dev.assami.signaltrack")
            }) { Text(tr(UiStrings.update)) }
        },
    )
}

/** S-06 : prévient avant qu'un export ne quitte l'application. */
@Composable
fun rememberShareWarning(): (suspend () -> Unit) -> Unit {
    var pending by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    val act = rememberAction()
    pending?.let { send ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(tr(UiStrings.share)) },
            text = { Text(tr(UiStrings.shareWarning)) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    act(send)
                }) { Text(tr(UiStrings.share)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(tr(UiStrings.cancel)) } },
        )
    }
    return remember { { send -> pending = send } }
}

/** Lance une action asynchrone et affiche l'erreur dans la barre de message. */
@Composable
fun rememberAction(): (suspend () -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    return remember(scope, snackbar) {
        { block -> scope.launch { runCatching { block() }.onFailure { snackbar.showSnackbar(it.message ?: L10n.t(UiStrings.genericError)) } } }
    }
}
