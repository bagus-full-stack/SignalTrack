package dev.assami.signaltrack.core.wifi

import dev.assami.signaltrack.core.CoreStrings
import dev.assami.signaltrack.core.L10n.t
import dev.assami.signaltrack.core.line.LineQuality
import dev.assami.signaltrack.core.line.ProbeResult
import dev.assami.signaltrack.core.model.PlatformCapabilities
import dev.assami.signaltrack.core.model.WifiBand
import dev.assami.signaltrack.core.model.WifiNetwork
import kotlin.math.abs

/** Occupation d'un canal (F-WIF-03). */
data class ChannelLoad(
    val band: WifiBand,
    val channel: Int,
    val networks: Int,
    /** Charge pondérée : réseaux forts et canaux qui se chevauchent comptent davantage. */
    val score: Double,
)

object ChannelAnalyzer {
    /** Canaux sans chevauchement recommandés en 2,4 GHz. */
    val RECOMMENDED_24 = listOf(1, 6, 11)

    /** Canaux 5 GHz hors DFS (UNII-1 et UNII-3), utilisables sans contrainte radar. */
    val RECOMMENDED_5 = listOf(36, 40, 44, 48, 149, 153, 157, 161, 165)

    /** Canaux 6 GHz « PSC », ceux que les appareils explorent en premier. */
    val RECOMMENDED_6 = (5..229 step 16).toList()

    private fun weight(rssi: Int?): Double {
        val r = rssi ?: -80
        // -40 dBm pèse 1,0 ; -90 dBm pèse 0,1.
        return (((r + 90).coerceIn(0, 50)) / 50.0 * 0.9) + 0.1
    }

    fun load(
        networks: List<WifiNetwork>,
        band: WifiBand,
    ): List<ChannelLoad> {
        val inBand = networks.filter { it.band == band && it.channel != null }
        val candidates =
            when (band) {
                WifiBand.GHZ_2_4 -> (1..13).toList()
                WifiBand.GHZ_5 -> (inBand.mapNotNull { it.channel } + RECOMMENDED_5).distinct().sorted()
                WifiBand.GHZ_6 -> if (inBand.isEmpty()) emptyList() else (inBand.mapNotNull { it.channel } + RECOMMENDED_6).distinct().sorted()
                else -> emptyList()
            }
        return candidates.map { ch ->
            var score = 0.0
            var count = 0
            for (n in inBand) {
                val c = n.channel!!
                val overlap =
                    if (band == WifiBand.GHZ_2_4) {
                        // Un canal de 20 MHz déborde sur ±4 canaux en 2,4 GHz.
                        val d = abs(c - ch)
                        if (d > 4) 0.0 else (5 - d) / 5.0
                    } else if (c == ch) {
                        1.0
                    } else {
                        0.0
                    }
                if (c == ch) count++
                score += overlap * weight(n.rssi)
            }
            ChannelLoad(band, ch, count, score)
        }
    }

    /** Meilleur canal parmi les canaux recommandés, ou null si aucune donnée. */
    fun bestChannel(
        networks: List<WifiNetwork>,
        band: WifiBand,
    ): ChannelLoad? {
        val recommended =
            when (band) {
                WifiBand.GHZ_2_4 -> RECOMMENDED_24
                WifiBand.GHZ_6 -> RECOMMENDED_6
                else -> RECOMMENDED_5
            }
        return load(networks, band).filter { it.channel in recommended }.minByOrNull { it.score }
    }
}

enum class Certainty { LOW, MEDIUM, HIGH }

enum class AdviceKind { CHANGE_CHANNEL, SWITCH_TO_5GHZ, MOVE_CLOSER, CHECK_LINE, NONE }

/** Recommandation de l'assistant (F-WAS-01), toujours justifiée par une mesure. */
data class Advice(
    val kind: AdviceKind,
    val title: String,
    val detail: String,
    val evidence: String,
    val certainty: Certainty,
    val priority: Int,
)

data class WifiContext(
    val connected: WifiNetwork?,
    /** Réseaux environnants ; vide sur iOS (aucun scan). */
    val nearby: List<WifiNetwork>,
    val probe: ProbeResult?,
    val quality: LineQuality?,
    /** Le réseau connecté émet-il aussi en 5 GHz (même SSID vu en 5 GHz) ? */
    val capabilities: PlatformCapabilities,
)

/**
 * Assistant de dépannage Wi-Fi (section 5.17) : règles locales, documentées et versionnées.
 * L'application ne modifie jamais la configuration d'un routeur (F-WAS-04).
 */
object WifiAdvisor {
    const val RULES_VERSION = 1

    @Suppress("ComplexCondition", "CyclomaticComplexMethod")
    fun advise(ctx: WifiContext): List<Advice> {
        val out = mutableListOf<Advice>()
        val connected = ctx.connected
        val rssi = connected?.rssi

        // Règle 1 : canal 2,4 GHz encombré (scan requis, donc Android).
        if (ctx.capabilities.wifiScan && connected?.band == WifiBand.GHZ_2_4 && connected.channel != null) {
            val loads = ChannelAnalyzer.load(ctx.nearby.filter { it.bssid != connected.bssid }, WifiBand.GHZ_2_4)
            val current = loads.firstOrNull { it.channel == connected.channel }
            val best = ChannelAnalyzer.bestChannel(ctx.nearby.filter { it.bssid != connected.bssid }, WifiBand.GHZ_2_4)
            if (current != null && best != null && best.channel != connected.channel && current.score - best.score >= 1.0) {
                out +=
                    Advice(
                        AdviceKind.CHANGE_CHANNEL,
                        t(CoreStrings.moveTheRouterToChannel(best.channel)),
                        t(CoreStrings.channelIsSharedWithNeighbouring(connected.channel)),
                        t(CoreStrings.loadOnChannelChannelNetworks(connected.channel, fmt(current.score), best.channel, fmt(best.score), ctx.nearby.size)),
                        if (current.score - best.score >= 2.5) Certainty.HIGH else Certainty.MEDIUM,
                        priority = 2,
                    )
            }
        }

        // Règle 2 : connecté en 2,4 GHz alors que le même réseau existe en 5 GHz avec un signal suffisant.
        if (ctx.capabilities.wifiScan && connected?.band == WifiBand.GHZ_2_4 && connected.ssid != null) {
            val fiveGhz =
                ctx.nearby
                    .filter { it.ssid == connected.ssid && it.band == WifiBand.GHZ_5 }
                    .maxByOrNull { it.rssi ?: -100 }
            if (fiveGhz?.rssi != null && fiveGhz.rssi >= -70) {
                out +=
                    Advice(
                        AdviceKind.SWITCH_TO_5GHZ,
                        t(CoreStrings.useThe5GhzBand),
                        t(CoreStrings.yourNetworkAlsoBroadcastsOn),
                        t(CoreStrings.sameNetworkSeenOn5(fiveGhz.rssi, fiveGhz.channel)),
                        Certainty.MEDIUM,
                        priority = 3,
                    )
            }
        }

        // Règle 3 : signal faible (Android seulement, faute de RSSI sur iOS).
        if (rssi != null && rssi < -75) {
            out +=
                Advice(
                    AdviceKind.MOVE_CLOSER,
                    t(CoreStrings.moveThePhoneOrRouter),
                    t(CoreStrings.signalIsWeakHereA),
                    t(CoreStrings.measuredSignalDbmComfortThreshold(rssi)),
                    if (rssi < -82) Certainty.HIGH else Certainty.MEDIUM,
                    priority = 1,
                )
        }

        // Règle 4 : pertes ou latence élevées malgré un bon signal → la ligne est en cause.
        val probe = ctx.probe
        if (probe?.medianMs != null) {
            val goodSignal = rssi == null || rssi >= -67
            val bad = probe.lossPct > 5.0 || probe.medianMs > 200.0
            if (bad && goodSignal) {
                out +=
                    Advice(
                        AdviceKind.CHECK_LINE,
                        t(CoreStrings.checkTheRouterOrLine),
                        t(CoreStrings.wiFiLooksFineBut),
                        t(CoreStrings.medianLatency) + " ${fmt(probe.medianMs)} ms, " + t(CoreStrings.loss) + " ${fmt(probe.lossPct)} %" +
                            (rssi?.let { ", signal $it dBm" } ?: "") + ".",
                        if (rssi != null) Certainty.MEDIUM else Certainty.LOW,
                        priority = if (probe.lossPct >= 100.0) 0 else 1,
                    )
            }
        }

        if (out.isEmpty()) {
            out +=
                Advice(
                    AdviceKind.NONE,
                    t(CoreStrings.noProblemDetected),
                    t(CoreStrings.availableReadingsAreWithinUsual),
                    buildString {
                        append(if (rssi != null) "Signal $rssi dBm" else t(CoreStrings.wiFiSignalCannotBe))
                        probe?.medianMs?.let { append(t(CoreStrings.latencyMsLoss(fmt(it), fmt(probe.lossPct)))) }
                        append('.')
                    },
                    Certainty.LOW,
                    priority = 9,
                )
        }
        return out.sortedBy { it.priority }
    }

    private fun fmt(v: Double): String {
        val rounded = kotlin.math.round(v * 10) / 10
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    /** Écart avant/après une action (F-WAS-03). */
    fun compare(
        before: ProbeResult,
        after: ProbeResult,
        rssiBefore: Int?,
        rssiAfter: Int?,
    ): String {
        val parts = mutableListOf<String>()
        if (rssiBefore != null && rssiAfter != null) parts += "signal ${signed(rssiAfter - rssiBefore)} dB"
        if (before.medianMs != null && after.medianMs != null) {
            parts += t(CoreStrings.latency) + " ${signed((after.medianMs - before.medianMs).toInt())} ms"
        }
        parts += t(CoreStrings.loss) + " ${signed((after.lossPct - before.lossPct).toInt())} points"
        return t(CoreStrings.afterTheAction) + parts.joinToString(", ") + "."
    }

    private fun signed(v: Int) = if (v > 0) "+$v" else v.toString()
}
