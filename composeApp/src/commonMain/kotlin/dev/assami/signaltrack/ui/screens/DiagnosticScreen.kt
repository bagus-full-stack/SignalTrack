package dev.assami.signaltrack.ui.screens

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import dev.assami.signaltrack.shared.util.IsoTime
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.LocalPlatformUi
import dev.assami.signaltrack.ui.components.KeyValue
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.clock
import dev.assami.signaltrack.ui.components.rel
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.UiStrings
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberShareWarning

/** Cahier des charges §13 : état de l'application, exportable à la demande de l'utilisateur. */
@Composable
fun DiagnosticScreen() {
    val graph = LocalGraph.current
    val platform = LocalPlatformUi.current
    val perms by platform.permissions.collectAsState()
    val tracking by graph.tracking.state.collectAsState()
    val journal by remember { graph.store.observeJournal(JOURNAL_ENTRIES) }.collectAsState(emptyList())
    val wifiConnected by produceState(false) { value = runCatching { graph.platform.wifi.connected() }.getOrNull() != null }
    val warnThenShare = rememberShareWarning()
    val lang = LocalLang.current
    val now = rememberNow(30_000)

    fun state(granted: Boolean) = if (granted) UiStrings.allowed else UiStrings.refused
    val info = graph.platform.info
    val rows =
        listOf(
            tr(UiStrings.version) to info.appVersion,
            tr(UiStrings.platformName) to info.platform.name,
            tr(UiStrings.bluetooth) to "${tr(state(perms.bluetooth))} · ${tracking.radio.name}",
            tr(UiStrings.notifications) to tr(state(perms.notifications)),
            tr(UiStrings.wiFiDetailsOptional) to tr(state(perms.wifiDetails)),
            tr(UiStrings.wiFi) to tr(if (wifiConnected) UiStrings.wiFiConnected else UiStrings.wiFiNotConnected),
        )
    val export = tr(UiStrings.exportDiagnostics)

    Screen(tr(UiStrings.diagnostics), back = true) {
        item { SectionCard { rows.forEach { (k, v) -> KeyValue(k, v) } } }
        item {
            TextButton(onClick = {
                // S-07 : ni nom d'appareil ni détail, seulement le type et l'heure des événements.
                val log = journal.map { "${IsoTime.format(it.occurredMs)} ${it.type.api}" }
                warnThenShare { platform.shareText((rows.map { "${it.first}: ${it.second}" } + log).joinToString("\n")) }
            }) { Text(export) }
        }
        items(journal.size) { i ->
            val e = journal[i]
            KeyValue(describe(e, null, lang).second, rel(e.occurredMs, now) + " · " + clock(e.occurredMs, platform.utcOffsetMinutes()))
        }
    }
}

private const val JOURNAL_ENTRIES = 500
