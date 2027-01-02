package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.shared.model.UserSettings
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.ProximityRings
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction

/**
 * Accueil en 3 étapes (F-UX-01) : à quoi sert l'application, ce qui reste privé,
 * puis les autorisations, chacune expliquée avant la demande du système.
 * « Essayer sans appareil » ouvre le mode démo à tout moment.
 */
@Composable
fun OnboardingScreen() {
    val graph = LocalGraph.current
    val platform = LocalPlatformUi.current
    val perms by platform.permissions.collectAsState()
    val act = rememberAction()
    var step by remember { mutableIntStateOf(0) }
    val language =
        remember { graph.store.observeSettings() }
            .collectAsState(UserSettings())
            .value.language

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(3) { i ->
                Surface(
                    shape = CircleShape,
                    color = if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(4.dp).size(if (i == step) 10.dp else 8.dp),
                ) {}
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (step) {
                0 -> {
                    ChoiceChips(listOf("auto" to tr(UiStrings.phoneLanguage), "fr" to "Français", "en" to "English"), language ?: "auto") { l ->
                        act { graph.repo.updateSettings { it.copy(language = l.takeIf { v -> v != "auto" }) } }
                    }
                    ProximityRings(ProximityLevel.CLOSE, size = 200)
                    Text(tr(UiStrings.findYourBluetoothThings), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(
                        tr(UiStrings.earbudsWatchTagSmartKeys),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Feature(Icons.Outlined.TrackChanges, tr(UiStrings.hotColdModeToFind))
                    Feature(Icons.Outlined.Wifi, tr(UiStrings.wiFiDiagnosisAndConnection))
                    Feature(Icons.Outlined.NotificationsActive, tr(UiStrings.leftBehindAlertsEvenThrough))
                }

                1 -> {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(tr(UiStrings.yourDataStaysYours), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Feature(Icons.Filled.CheckCircle, tr(UiStrings.worksWithoutAnAccountEverything))
                    Feature(Icons.Filled.CheckCircle, tr(UiStrings.bluetoothAddressesAndRawReadings))
                    Feature(Icons.Filled.CheckCircle, tr(UiStrings.encryptedLocalDatabaseNoAds))
                    Feature(Icons.Filled.CheckCircle, tr(UiStrings.optionalAccountToSyncSeveral))
                }

                else -> {
                    Text(tr(UiStrings.twoPermissionsAreEnough), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    PermissionCard(
                        Icons.Outlined.Bluetooth,
                        tr(UiStrings.bluetooth),
                        tr(UiStrings.toDetectDevicesAroundYou),
                        perms.bluetooth,
                    ) { platform.request(PermissionKind.BLUETOOTH) }
                    PermissionCard(
                        Icons.Outlined.NotificationsActive,
                        tr(UiStrings.notifications),
                        tr(UiStrings.toWarnYouWhenAn),
                        perms.notifications,
                    ) { platform.request(PermissionKind.NOTIFICATIONS) }
                    PermissionCard(
                        Icons.Outlined.Wifi,
                        tr(UiStrings.wiFiDetailsOptional),
                        if (platform.isIos) {
                            tr(UiStrings.toShowTheNetworkName)
                        } else {
                            tr(UiStrings.toShowTheNetworkName2)
                        },
                        perms.wifiDetails,
                    ) { platform.request(PermissionKind.WIFI_DETAILS) }
                }
            }
        }
        if (step < 2) {
            PrimaryAction(tr(UiStrings.label_continue)) { step++ }
        } else {
            PrimaryAction(tr(UiStrings.continueWithoutAccount)) { act { graph.completeOnboarding() } }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = {
            act {
                graph.setDemo(true)
                graph.completeOnboarding()
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Text(tr(UiStrings.tryWithoutADeviceDemo))
        }
    }
}

@Composable
private fun Feature(
    icon: ImageVector,
    text: String,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    body: String,
    granted: Boolean,
    onRequest: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            if (granted) {
                Icon(Icons.Filled.CheckCircle, tr(UiStrings.granted), tint = MaterialTheme.colorScheme.secondary)
            } else {
                OutlinedButton(onClick = onRequest) { Text(tr(UiStrings.allow)) }
            }
        }
    }
    Box {}
}
