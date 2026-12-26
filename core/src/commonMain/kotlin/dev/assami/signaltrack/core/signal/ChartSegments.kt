package dev.assami.signaltrack.core.signal

/** Découpe une série horodatée là où la mesure s'interrompt : la courbe ne doit pas relier un trou. */
fun chartSegments(
    times: List<Long>,
    maxGapMs: Long,
): List<IntRange> {
    if (times.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var start = 0
    for (i in 1 until times.size) {
        if (times[i] - times[i - 1] > maxGapMs) {
            out += start until i
            start = i
        }
    }
    out += start until times.size
    return out
}
