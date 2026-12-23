@file:Suppress("MatchingDeclarationName")

package dev.assami.signaltrack.core.wifi

/** Point mesuré sur le plan : [x] et [y] entre 0 et 1. */
data class HeatPoint(
    val x: Float,
    val y: Float,
    val rssi: Int,
    val name: String,
) {
    fun encode() = "$x;$y;$rssi;${name.replace('\n', ' ')}"

    companion object {
        @Suppress("ReturnCount")
        fun decode(line: String): HeatPoint? {
            val p = line.split(';', limit = 4)
            if (p.size < 4) return null
            return HeatPoint(p[0].toFloatOrNull() ?: return null, p[1].toFloatOrNull() ?: return null, p[2].toIntOrNull() ?: return null, p[3])
        }
    }
}

fun heatColor(rssi: Int): String =
    when {
        rssi >= -55 -> "#16A34A"
        rssi >= -67 -> "#84CC16"
        rssi >= -75 -> "#D97706"
        else -> "#DC2626"
    }

/** Image exportable de la carte. */
fun heatmapSvg(points: List<HeatPoint>): String =
    buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"800\" height=\"800\" viewBox=\"0 0 800 800\">")
        append("<rect width=\"800\" height=\"800\" fill=\"#FFFFFF\" stroke=\"#94A3B8\"/>")
        for (p in points) {
            val x = (p.x * 800).toInt()
            val y = (p.y * 800).toInt()
            val label =
                p.name
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
            append("<circle cx=\"$x\" cy=\"$y\" r=\"60\" fill=\"${heatColor(p.rssi)}\" opacity=\"0.5\"/>")
            append("<text x=\"$x\" y=\"$y\" font-size=\"20\" text-anchor=\"middle\">$label ${p.rssi} dBm</text>")
        }
        append("</svg>")
    }
