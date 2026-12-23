package dev.assami.signaltrack.shared.util

import dev.assami.signaltrack.core.export.Iso8601

/** Conversion ISO 8601 ⇄ epoch ms, sans dépendance (formats renvoyés par PostgREST compris). */
object IsoTime {
    fun format(epochMs: Long): String = Iso8601.format(epochMs)

    private val pattern =
        Regex(
            """^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?(Z|[+-]\d{2}(?::?\d{2})?)?$""",
        )

    fun parse(text: String): Long? {
        val m = pattern.matchEntire(text.trim()) ?: return null
        val g = m.groupValues
        val y = g[1].toLong()
        val mo = g[2].toLong()
        val d = g[3].toLong()
        if (mo !in 1..12 || d !in 1..31) return null
        val h = g[4].toLong()
        val mi = g[5].toLong()
        val s = g[6].ifEmpty { "0" }.toLong()
        val ms =
            g[7]
                .ifEmpty { "0" }
                .padEnd(3, '0')
                .take(3)
                .toLong()
        val offsetMin =
            when (val z = g[8]) {
                "", "Z" -> {
                    0L
                }

                else -> {
                    val sign = if (z[0] == '-') -1 else 1
                    val digits = z.substring(1).replace(":", "")
                    val oh = digits.take(2).toLong()
                    val om = if (digits.length >= 4) digits.substring(2, 4).toLong() else 0L
                    sign * (oh * 60 + om)
                }
            }
        val days = daysFromCivil(y, mo, d)
        return days * 86_400_000L + h * 3_600_000L + mi * 60_000L + s * 1000L + ms - offsetMin * 60_000L
    }

    /** Algorithme de Howard Hinnant : année, mois, jour vers jours depuis 1970-01-01. */
    fun daysFromCivil(
        y0: Long,
        m: Long,
        d: Long,
    ): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = if (m > 2) m - 3 else m + 9
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}

/** Comparaison de versions « majeur.mineur.correctif » (blocage de version minimale). */
object SemVer {
    fun compare(
        a: String,
        b: String,
    ): Int {
        val pa = a.split('.', '-').take(3).map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.', '-').take(3).map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) {
            val c = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun isBelow(
        current: String,
        minimum: String,
    ) = compare(current, minimum) < 0
}
