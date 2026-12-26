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

/** Indice de l'instant le plus proche de [t] dans une liste triée et non vide. */
fun nearestIndex(
    times: List<Long>,
    t: Long,
): Int {
    val found = times.binarySearch(t)
    if (found >= 0) return found
    val after = (-found - 1).coerceAtMost(times.lastIndex)
    val before = (after - 1).coerceAtLeast(0)
    return if (t - times[before] <= times[after] - t) before else after
}
