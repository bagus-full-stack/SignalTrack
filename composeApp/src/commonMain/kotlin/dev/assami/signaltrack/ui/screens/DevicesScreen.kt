package dev.assami.signaltrack.ui.screens

import dev.assami.signaltrack.ui.components.signalText
import dev.assami.signaltrack.ui.components.SliderRow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.ScannedDevice
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.shared.engine.LiveDevice
import dev.assami.signaltrack.shared.platform.RadioState
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalNav
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.PermissionKind
import dev.assami.signaltrack.ui.Route
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BannerTone
import dev.assami.signaltrack.ui.components.ChoiceChips
import dev.assami.signaltrack.ui.components.EmptyState
import dev.assami.signaltrack.ui.components.PrimaryAction
import dev.assami.signaltrack.ui.components.ProximityDot
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.proximityLabel
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction

/** Accueil : les appareils suivis, du plus proche au plus éloigné. */
@Composable
fun DevicesScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val platform = LocalPlatformUi.current
    val state by graph.tracking.state.collectAsState()
    val status by graph.status.collectAsState()
    val perms by platform.permissions.collectAsState()
    val now = rememberNow()
    val act = rememberAction()

    // Le scan tourne tant que l'écran est visible (le service de fond prend le relais sur Android si des alertes existent).
    DisposableEffect(perms.bluetooth, status.demo) {
        if (perms.bluetooth || status.demo) graph.startScan()
        onDispose { }
    }

    Box(Modifier.fillMaxSize()) {
        Screen(tr("Mes appareils", "My devices")) {
            if (status.demo) item { Banner(tr("Mode démo : signaux simulés.", "Demo mode: simulated signals."), actionLabel = tr("Quitter", "Exit")) { act { graph.setDemo(false) } } }
            if (!perms.bluetooth && !status.demo) item {
                Banner(tr("Le Bluetooth n'est pas autorisé : impossible de détecter vos appareils.", "Bluetooth is not allowed: devices cannot be detected."),
                    BannerTone.WARNING, tr("Autoriser", "Allow")) { platform.request(PermissionKind.BLUETOOTH) }
            } else if (state.radio == RadioState.OFF) item {
                Banner(tr("Le Bluetooth est désactivé. Activez-le dans les réglages rapides.", "Bluetooth is off. Turn it on in quick settings."), BannerTone.WARNING)
            }
            status.updateAvailable?.let { v -> item { Banner(tr("La version $v est disponible.", "Version $v is available.")) } }

            if (state.tracked.isEmpty()) item {
                EmptyState(
                    Icons.Outlined.BluetoothSearching,
                    tr("Aucun appareil suivi", "No tracked device"),
                    tr("Ajoutez vos écouteurs, votre montre ou une balise pour savoir où ils sont et être prévenu en cas d'oubli.",
                        "Add your earbuds, watch or tag to know where they are and be warned if you leave them."),
                ) {
                    PrimaryAction(tr("Ajouter un appareil", "Add a device")) { nav.go(Route.Scan) }
                    if (!status.demo) TextButton(onClick = { act { graph.setDemo(true) } }) { Text(tr("Essayer le mode démo", "Try demo mode")) }
                }
            } else {
                if (state.tracked.size > 1) item { TextButton(onClick = { nav.go(Route.Overlay) }) { Text(tr("Comparer les courbes", "Compare curves")) } }
            items(state.tracked, key = { it.record.id }) { d -> TrackedCard(d, now) { nav.go(Route.Device(d.record.id)) } }
            }
        }
        if (state.tracked.isNotEmpty()) ExtendedFloatingActionButton(
            onClick = { nav.go(Route.Scan) },
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text(tr("Ajouter", "Add")) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}

@Composable
private fun TrackedCard(d: LiveDevice, now: Long, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ProximityDot(d.proximity)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.record.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (d.inRange) proximityLabel(d.proximity) + (d.smoothedRssi?.let { " · " + signalText(it) } ?: "")
                    else tr("Vu ", "Seen ") + rel(d.lastSeenMs, now),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(proximityLabel(d.proximity), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Ajout d'un appareil : liste des appareils détectés, le plus fort en haut, avec recherche et filtres. */
@Composable
fun ScanScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val state by graph.tracking.state.collectAsState()
    val act = rememberAction()
    var query by remember { mutableStateOf(state.filter.nameQuery) }
    var uuid by remember { mutableStateOf(state.filter.serviceUuid?.substring(4, 8) ?: "") }
    var showFilters by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<ScannedDevice?>(null) }
    val trackedIds = state.tracked.mapNotNull { it.record.platformId }.toSet()

    DisposableEffect(Unit) { graph.startScan(); onDispose { } }

    Screen(tr("Ajouter un appareil", "Add a device"), back = true, actions = {
        androidx.compose.material3.IconButton(onClick = { showFilters = !showFilters }) { Icon(Icons.Outlined.FilterList, tr("Filtres", "Filters")) }
    }) {
        item {
            Text(
                tr("Approchez l'appareil du téléphone : il remonte en tête de liste.", "Bring the device close to the phone: it moves to the top."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; graph.setScanFilter(state.filter.copy(nameQuery = it), state.order) },
                label = { Text(tr("Rechercher par nom", "Search by name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showFilters) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChoiceChips(
                    listOf(SortOrder.SIGNAL.name to tr("Signal", "Signal"), SortOrder.NAME.name to tr("Nom", "Name"), SortOrder.RECENT.name to tr("Récents", "Recent")),
                    state.order.name,
                ) { graph.setScanFilter(state.filter, SortOrder.valueOf(it)) }
                SwitchRow(tr("Masquer les appareils sans nom", "Hide unnamed devices"), checked = state.filter.hideUnnamed) {
                    graph.setScanFilter(state.filter.copy(hideUnnamed = it), state.order)
                }
                SwitchRow(tr("Seulement à portée", "In range only"), checked = state.filter.onlyInRange) {
                    graph.setScanFilter(state.filter.copy(onlyInRange = it), state.order)
                }
                var minRssi by remember(state.filter.minRssi) { mutableFloatStateOf((state.filter.minRssi ?: -100).toFloat()) }
                SliderRow(tr("Signal minimal", "Minimum signal"), if (minRssi <= -100f) tr("aucun", "none") else "${minRssi.toInt()} dBm", minRssi, -100f..-40f,
                    onChange = { minRssi = it.toInt().toFloat() },
                    onDone = { graph.setScanFilter(state.filter.copy(minRssi = minRssi.toInt().takeIf { it > -100 }), state.order) })
                OutlinedTextField(uuid, { v ->
                    uuid = v.filter { it.isLetterOrDigit() }.take(4)
                    // Services Bluetooth courants : 4 chiffres hexadécimaux, ex. 180F (batterie).
                    val full = uuid.takeIf { it.length == 4 }?.let { "0000${it.lowercase()}-0000-1000-8000-00805f9b34fb" }
                    graph.setScanFilter(state.filter.copy(serviceUuid = full), state.order)
                }, label = { Text(tr("Service (UUID court, ex. 180F)", "Service (short UUID, e.g. 180F)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { query = ""; uuid = ""; graph.setScanFilter(DeviceFilter(), SortOrder.SIGNAL) }) { Text(tr("Réinitialiser", "Reset")) }
            }
        }
        if (state.nearby.isEmpty()) item {
            EmptyState(Icons.Outlined.Sensors, tr("Recherche en cours…", "Searching…"),
                tr("Vérifiez que l'appareil est allumé et en mode visible (appairage).", "Make sure the device is on and discoverable (pairing mode)."))
        }
        items(state.nearby, key = { it.platformId }) { d ->
            val already = d.platformId in trackedIds
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProximityDot(d.proximity)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name ?: tr("Appareil sans nom", "Unnamed device"), style = MaterialTheme.typography.titleMedium)
                        Text("${proximityLabel(d.proximity)} · ${signalText(d.smoothedRssi)}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (already) Text(tr("Suivi", "Tracked"), color = MaterialTheme.colorScheme.secondary)
                    else TextButton(onClick = { naming = d }) { Text(tr("Suivre", "Track")) }
                }
            }
        }
    }

    naming?.let { d ->
        var name by remember(d.platformId) { mutableStateOf(d.name ?: "") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text(tr("Nommer l'appareil", "Name the device")) },
            text = {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text(tr("Nom (ex. Clés de la maison)", "Name (e.g. House keys)")) }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    naming = null
                    act { val r = graph.tracking.track(d, name); nav.back(); nav.go(Route.Device(r.id)) }
                }) { Text(tr("Suivre", "Track")) }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text(tr("Annuler", "Cancel")) } },
        )
    }
}
