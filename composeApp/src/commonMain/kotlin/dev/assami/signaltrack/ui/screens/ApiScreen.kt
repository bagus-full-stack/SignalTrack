package dev.assami.signaltrack.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.assami.signaltrack.shared.pro.LocalApi
import dev.assami.signaltrack.ui.LocalGraph
import dev.assami.signaltrack.ui.components.Banner
import dev.assami.signaltrack.ui.components.BannerTone
import dev.assami.signaltrack.ui.components.ChoiceChips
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

    Screen(tr("API locale", "Local API"), back = true) {
        item {
            SectionCard {
                SwitchRow(
                    tr("API locale (port ${LocalApi.PORT})", "Local API (port ${LocalApi.PORT})"),
                    tr(
                        "Appareils et événements en lecture seule : GET /devices et /events. Arrêtée à la fermeture de l'application.",
                        "Devices and events, read only: GET /devices and /events. Stops when the app closes.",
                    ),
                    checked = state.running,
                    onChange = { on -> act { if (on) graph.api.start(lan) else graph.api.stop() } },
                )
            }
        }
        item {
            SectionCard(tr("Mode d'écoute", "Listening mode")) {
                ChoiceChips(
                    listOfNotNull("loop" to tr("Ce téléphone", "This phone"), ip?.let { "lan" to tr("Réseau local", "Local network") }),
                    if (lan) "lan" else "loop",
                ) {
                    lan = it == "lan"
                    if (state.running) act { graph.api.start(lan) }
                }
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
        val token = state.token ?: return@Screen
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
