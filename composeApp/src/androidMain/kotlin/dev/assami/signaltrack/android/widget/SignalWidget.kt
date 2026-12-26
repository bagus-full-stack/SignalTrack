package dev.assami.signaltrack.android.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.assami.signaltrack.android.MainActivity
import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.shared.platform.WidgetBridge
import dev.assami.signaltrack.shared.platform.WidgetItem
import dev.assami.signaltrack.shared.platform.WidgetSnapshot
import dev.assami.signaltrack.ui.i18n.UiStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Widget d'écran d'accueil (F-WID-01) : jusqu'à 4 appareils, proximité et dernière détection. */
class SignalWidget : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val items = GlanceWidgetBridge.read(context)
        provideContent { GlanceTheme { Content(items, System.currentTimeMillis()) } }
    }

    @Composable
    private fun Content(
        items: List<WidgetItem>,
        now: Long,
    ) {
        Column(
            GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(20.dp)
                .padding(12.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Text("SignalTrack", style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GlanceTheme.colors.onSurface))
            Spacer(GlanceModifier.size(6.dp))
            if (items.isEmpty()) Text(t(UiStrings.noTrackedDevice), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant))
            items.forEach { item ->
                Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(GlanceModifier.size(10.dp).cornerRadius(5.dp).background(ColorProvider(color(item.proximity)))) {}
                    Spacer(GlanceModifier.width(8.dp))
                    Text(item.label, style = TextStyle(color = GlanceTheme.colors.onSurface), modifier = GlanceModifier.defaultWeight())
                    Text(value(item, now), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                }
            }
        }
    }

    private fun color(p: String) =
        when (p) {
            "VERY_CLOSE" -> Color(0xFF0E7A4A)
            "CLOSE" -> Color(0xFF1668B3)
            "FAR" -> Color(0xFF9A5B00)
            else -> Color(0xFF5F6673)
        }

    /** Niveau, RSSI lissé et heure de la dernière valeur ; « ancien » au-delà de 10 min (F-WGT-01). */
    private fun value(
        i: WidgetItem,
        now: Long,
    ): String {
        val seen = i.lastSeenMs ?: return label(i, now)
        val time =
            java.text.DateFormat
                .getTimeInstance(java.text.DateFormat.SHORT)
                .format(java.util.Date(seen))
        val old = if (now - seen > STALE_MS) " · " + t(UiStrings.old) else ""
        return listOfNotNull(label(i, now), i.rssi?.let { "$it dBm" }, time).joinToString(" · ") + old
    }

    private fun label(
        i: WidgetItem,
        now: Long,
    ): String =
        when (i.proximity) {
            "VERY_CLOSE" -> {
                t(UiStrings.veryClose)
            }

            "CLOSE" -> {
                t(UiStrings.close)
            }

            "FAR" -> {
                t(UiStrings.far)
            }

            else -> {
                i.lastSeenMs?.let {
                    val m = (now - it) / 60_000
                    if (m < 60) t(UiStrings.minAgo(m)) else t(UiStrings.hAgo(m / 60))
                } ?: "—"
            }
        }
}

private const val STALE_MS = 10 * 60_000L

class SignalWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SignalWidget()
}

/** Publie l'état dans les préférences et rafraîchit le widget, au plus une fois toutes les 30 s. */
class GlanceWidgetBridge(
    private val context: Context,
    private val scope: CoroutineScope,
) : WidgetBridge {
    private var pending: Job? = null

    @Volatile private var dirty = false

    override fun publish(snapshot: WidgetSnapshot) {
        val json =
            JsonArray(
                snapshot.items.map { i ->
                    buildJsonObject {
                        put("id", i.deviceId)
                        put("label", i.label)
                        put("p", i.proximity)
                        put("rssi", i.rssi)
                        put("seen", i.lastSeenMs)
                    }
                },
            )
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, json.toString())
            .apply()
        dirty = true
        if (pending?.isActive == true) return
        pending =
            scope.launch {
                // Mise à jour immédiate puis, si l'état a encore changé pendant 30 s, une mise à jour finale.
                while (dirty) {
                    dirty = false
                    runCatching { SignalWidget().updateAll(context) }
                    delay(30_000)
                }
            }
    }

    companion object {
        private const val PREFS = "widget"
        private const val KEY = "snapshot"

        fun read(context: Context): List<WidgetItem> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
            return runCatching {
                Json.parseToJsonElement(raw).jsonArray.map {
                    val o = it.jsonObject
                    WidgetItem(
                        o["id"]!!.jsonPrimitive.content,
                        o["label"]!!.jsonPrimitive.content,
                        o["p"]!!.jsonPrimitive.content,
                        o["rssi"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
                        o["seen"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}
