package dev.assami.signaltrack.core.presence

/**
 * Machine d'états de présence d'un appareil (annexes techniques, partie E).
 * La même logique sert au téléphone (alertes locales) et à la sentinelle.
 *
 * Elle ne dépend d'aucune horloge : l'appelant fournit les horodatages, ce qui la rend
 * déterministe et testable.
 */
enum class PresenceState { UNKNOWN, PRESENT, WEAK, ABSENT, LOST }

sealed class PresenceEvent {
    abstract val timestampMs: Long

    /** Le RSSI lissé est resté sous le seuil pendant [PresenceConfig.weakDelayMs] (F-ALR-01). */
    data class ThresholdCrossed(
        override val timestampMs: Long,
        val rssi: Double,
        val thresholdDbm: Int,
    ) : PresenceEvent()

    /** Aucune détection pendant le délai de perte (F-ALR-02). */
    data class Lost(
        override val timestampMs: Long,
        val lastSeenMs: Long,
    ) : PresenceEvent()

    /** Première détection après une perte. */
    data class Recovered(
        override val timestampMs: Long,
        val lostForMs: Long,
    ) : PresenceEvent()
}

data class PresenceConfig(
    /** Seuil d'alerte en dBm ; null = pas d'alerte de seuil. */
    val thresholdDbm: Int? = null,
    val hysteresisDb: Int = 3,
    val weakDelayMs: Long = 5_000,
    val recoverDelayMs: Long = 5_000,
    /** Sans annonce pendant ce délai, l'appareil passe en « absent ». */
    val absentAfterMs: Long = 10_000,
    /** Délai de perte, réglable de 10 s à 10 min (F-ALR-02). */
    val lossDelayMs: Long = 60_000,
    /** Écart minimal entre deux alertes identiques. */
    val minRepeatMs: Long = 60_000,
) {
    init {
        require(lossDelayMs in 10_000..600_000) { "Le délai de perte doit être compris entre 10 s et 10 min" }
        require(thresholdDbm == null || thresholdDbm in -110..-20) { "Seuil hors limites" }
        require(hysteresisDb >= 0 && weakDelayMs >= 0 && recoverDelayMs >= 0 && absentAfterMs > 0)
    }
}

/** État sérialisable, pour reprendre après un redémarrage du service. */
data class PresenceSnapshot(
    val state: PresenceState,
    val lastSeenMs: Long?,
    val lostAtMs: Long?,
    val lastThresholdAlertMs: Long?,
    val lastLossAlertMs: Long?,
)

class PresenceStateMachine(
    config: PresenceConfig = PresenceConfig(),
) {
    var config: PresenceConfig = config
        private set

    var state: PresenceState = PresenceState.UNKNOWN
        private set
    var lastSeenMs: Long? = null
        private set

    private var belowSinceMs: Long? = null
    private var aboveSinceMs: Long? = null
    private var lostAtMs: Long? = null
    private var lastThresholdAlertMs: Long? = null
    private var lastLossAlertMs: Long? = null
    private var resumedAtMs = 0L

    fun updateConfig(newConfig: PresenceConfig) {
        config = newConfig
        if (newConfig.thresholdDbm == null && state == PresenceState.WEAK) state = PresenceState.PRESENT
    }

    /** Nouvelle mesure lissée reçue à [timestampMs]. */
    fun onSample(
        smoothedRssi: Double,
        timestampMs: Long,
    ): List<PresenceEvent> {
        val events = mutableListOf<PresenceEvent>()
        lastSeenMs = timestampMs
        when (state) {
            PresenceState.LOST -> {
                val lostAt = lostAtMs ?: timestampMs
                events += PresenceEvent.Recovered(timestampMs, timestampMs - lostAt)
                state = PresenceState.PRESENT
                lostAtMs = null
                belowSinceMs = null
                aboveSinceMs = null
            }

            PresenceState.UNKNOWN, PresenceState.ABSENT -> {
                state = PresenceState.PRESENT
            }

            else -> {
                Unit
            }
        }
        val threshold = config.thresholdDbm ?: return events
        when {
            smoothedRssi < threshold -> {
                aboveSinceMs = null
                val since = belowSinceMs ?: timestampMs.also { belowSinceMs = it }
                if (state == PresenceState.PRESENT && timestampMs - since >= config.weakDelayMs) {
                    state = PresenceState.WEAK
                    val last = lastThresholdAlertMs
                    if (last == null || timestampMs - last >= config.minRepeatMs) {
                        lastThresholdAlertMs = timestampMs
                        events += PresenceEvent.ThresholdCrossed(timestampMs, smoothedRssi, threshold)
                    }
                }
            }

            smoothedRssi >= threshold + config.hysteresisDb -> {
                belowSinceMs = null
                if (state == PresenceState.WEAK) {
                    val since = aboveSinceMs ?: timestampMs.also { aboveSinceMs = it }
                    if (timestampMs - since >= config.recoverDelayMs) {
                        state = PresenceState.PRESENT
                        aboveSinceMs = null
                    }
                }
            }

            else -> {
                aboveSinceMs = null
            }
        }
        return events
    }

    /** L'écoute reprend après une suspension : le silence accumulé pendant ce temps ne prouve rien. */
    fun resume(nowMs: Long) {
        resumedAtMs = nowMs
    }

    /** Passage du temps sans mesure : à appeler régulièrement (par exemple chaque seconde). */
    fun onTick(nowMs: Long): List<PresenceEvent> {
        val seen = lastSeenMs ?: return emptyList()
        val silence = nowMs - maxOf(seen, resumedAtMs)
        if ((state == PresenceState.PRESENT || state == PresenceState.WEAK) && silence >= config.absentAfterMs) {
            state = PresenceState.ABSENT
            belowSinceMs = null
            aboveSinceMs = null
        }
        if (state == PresenceState.ABSENT && silence >= config.lossDelayMs) {
            state = PresenceState.LOST
            lostAtMs = nowMs
            val last = lastLossAlertMs
            if (last == null || nowMs - last >= config.minRepeatMs) {
                lastLossAlertMs = nowMs
                return listOf(PresenceEvent.Lost(nowMs, seen))
            }
        }
        return emptyList()
    }

    fun snapshot() = PresenceSnapshot(state, lastSeenMs, lostAtMs, lastThresholdAlertMs, lastLossAlertMs)

    fun restore(snapshot: PresenceSnapshot) {
        state = snapshot.state
        lastSeenMs = snapshot.lastSeenMs
        lostAtMs = snapshot.lostAtMs
        lastThresholdAlertMs = snapshot.lastThresholdAlertMs
        lastLossAlertMs = snapshot.lastLossAlertMs
        belowSinceMs = null
        aboveSinceMs = null
    }
}
