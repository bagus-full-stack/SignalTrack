package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.shared.pro.LocalApi
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BannerTone
import dev.assami.signaltrack.ui.components.Muted
import dev.assami.signaltrack.ui.components.SecondaryAction
import dev.assami.signaltrack.ui.components.SectionCard
import dev.assami.signaltrack.ui.components.SwitchRow
import dev.assami.signaltrack.ui.components.duration
import dev.assami.signaltrack.ui.i18n.LocalLang
import dev.assami.signaltrack.ui.i18n.tr
import dev.assami.signaltrack.ui.rememberAction
import io.github.alexzhirkevich.qrose.rememberQrCodePainter

/** Écran 31 : API locale en lecture seule, désactivée par défaut. */
@Composable
fun ApiScreen() {
    val graph = LocalGraph.current
    val act = rememberAction()
    val state by graph.api.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    val now = rememberNow(30_000)
    var lan by remember { mutableStateOf(state.lan) }
    var shown by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    // Sans adresse connue (iOS, pas de réseau), le mode « Réseau local » n'est pas proposé.
    val ip = remember { graph.platform.info.localIp() }
    val host = if (lan) ip.orEmpty() else "127.0.0.1"
    val url = "http://$host:${LocalApi.PORT}"

    Screen(tr("API locale", "Local API"), back = true, subtitle = tr("Lecture seule", "Read only")) {
        item {
            SectionCard {
                SwitchRow(
                    tr("API locale (port ${LocalApi.PORT})", "Local API (port ${LocalApi.PORT})"),
                    tr(
                        "Appareils et événements en lecture seule : GET\u00A0/\u2060devices et /\u2060events. Arrêtée à la fermeture de l'application.",
                        "Devices and events, read only: GET\u00A0/\u2060devices and /\u2060events. Stops when the app closes.",
                    ),
                    checked = state.running,
                    onChange = { on -> act { if (on) graph.api.start(lan) else graph.api.stop() } },
                )
            }
        }
        item {
            SectionCard(tr("Mode d'écoute", "Listening mode")) {
                listOfNotNull(
                    Triple(false, tr("Loopback (127.0.0.1)", "Loopback (127.0.0.1)"), tr("Accès local uniquement · par défaut", "This phone only · default")),
                    ip?.let { Triple(true, tr("Réseau local (LAN)", "Local network (LAN)"), "$it:${LocalApi.PORT}") },
                ).forEach { (value, title, detail) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(lan == value, role = Role.RadioButton) {
                            lan = value
                            if (state.running) act { graph.api.start(value) }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(lan == value, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(title)
                            Muted(detail)
                        }
                    }
                }
                Muted(tr("Aucune écriture ni modification de configuration possible via l'API.", "The API cannot write or change any setting."))
                Text(url, style = MaterialTheme.typography.bodySmall)
                if (lan) {
                    Banner(
                        tr(
                            "HTTP non chiffré : toute personne sur ce réseau peut lire le trafic et le jeton. Réseau de confiance uniquement.",
                            "Unencrypted HTTP: anyone on this network can read the traffic and the token. Trusted networks only.",
                        ),
                        BannerTone.WARNING,
                    )
                }
            }
        }
        val token = state.token
        if (token == null) {
            item { Banner(tr("Activez l'API pour obtenir un jeton et un QR code d'appairage.", "Turn the API on to get a token and a pairing QR code.")) }
            return@Screen
        }
        item {
            SectionCard(tr("Jeton d'accès", "Access token")) {
                Text(if (shown) token else "•".repeat(24))
                Text(
                    tr("Expire dans ", "Expires in ") + duration(LocalLang.current, (state.expiresMs - now).coerceAtLeast(0)),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { shown = !shown }) { Text(if (shown) tr("Masquer", "Hide") else tr("Afficher", "Show")) }
                TextButton(onClick = { clipboard.setText(AnnotatedString(token)) }) { Text(tr("Copier", "Copy")) }
                TextButton(onClick = { qr = !qr }) { Text(tr("Afficher le QR code", "Show QR code")) }
                if (qr) {
                    Image(
                        rememberQrCodePainter("""{"url":"$url","token":"$token"}"""),
                        tr("QR code d'appairage", "Pairing QR code"),
                        Modifier.background(Color.White).padding(12.dp).size(200.dp),
                    )
                }
                SecondaryAction(tr("Régénérer", "Regenerate")) { graph.api.regenerate() }
                SecondaryAction(tr("Révoquer le jeton", "Revoke token")) {
                    graph.api.revoke()
                    qr = false
                }
            }
        }
    }
}
