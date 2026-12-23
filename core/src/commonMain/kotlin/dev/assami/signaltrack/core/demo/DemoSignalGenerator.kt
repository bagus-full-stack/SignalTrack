package dev.assami.signaltrack.core.demo

import dev.assami.signaltrack.core.CoreStrings
import dev.assami.signaltrack.core.L10n
import dev.assami.signaltrack.core.model.Advertisement
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Mode démo (F-UX-04) : appareils et signaux simulés, reproductibles grâce à une graine fixe.
 * Sert aussi aux tests automatisés et aux captures d'écran des stores.
 */
enum class DemoProfile { STABLE, NOISY, DRIFT, DISAPPEARING }

data class DemoDevice(
    val platformId: String,
    val name: String,
    val profile: DemoProfile,
    val baseRssi: Int,
    val manufacturerId: Int? = 0x004C,
)

class DemoSignalGenerator(
    seed: Long = 42L,
    val devices: List<DemoDevice> = DEFAULT_DEVICES,
) {
    private val random = Random(seed)

    /** Annonces émises à l'instant [nowMs] depuis le début de la démo [startMs]. */
    fun tick(
        startMs: Long,
        nowMs: Long,
    ): List<Advertisement> {
        val t = (nowMs - startMs) / 1000.0
        return devices.mapNotNull { d ->
            val rssi: Double =
                when (d.profile) {
                    DemoProfile.STABLE -> {
                        d.baseRssi + gaussian(1.5)
                    }

                    DemoProfile.NOISY -> {
                        d.baseRssi + gaussian(6.0)
                    }

                    DemoProfile.DRIFT -> {
                        d.baseRssi - 15 * (0.5 - 0.5 * sin(2 * PI * t / 120.0)) + gaussian(3.0)
                    }

                    DemoProfile.DISAPPEARING -> {
                        // Visible 60 s, absent 45 s, en boucle.
                        if ((t % 105.0) > 60.0) return@mapNotNull null
                        d.baseRssi + gaussian(4.0)
                    }
                }
            Advertisement(
                platformId = d.platformId,
                name = d.name,
                rssi = rssi.toInt().coerceIn(-100, -30),
                timestampMs = nowMs,
                manufacturerId = d.manufacturerId,
                txPower = -59,
            )
        }
    }

    /** Bruit gaussien par la méthode de Box-Muller. */
    private fun gaussian(sigma: Double): Double {
        val u1 = random.nextDouble().coerceAtLeast(1e-12)
        val u2 = random.nextDouble()
        return sigma * kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * PI * u2)
    }

    companion object {
        val DEFAULT_DEVICES get() =
            listOf(
                DemoDevice("DEMO:00:00:00:00:01", L10n.t(CoreStrings.demoKeys), DemoProfile.STABLE, -58),
                DemoDevice("DEMO:00:00:00:00:02", L10n.t(CoreStrings.demoHeadset), DemoProfile.DRIFT, -66, 0x0075),
                DemoDevice("DEMO:00:00:00:00:03", L10n.t(CoreStrings.demoSensor), DemoProfile.NOISY, -72, null),
                DemoDevice("DEMO:00:00:00:00:04", L10n.t(CoreStrings.demoTag), DemoProfile.DISAPPEARING, -78, 0x0059),
            )
    }
}

/** Réseau simulé pour la démo de la surveillance de ligne : latences en ms, null = sonde perdue. */
class DemoLineGenerator(
    seed: Long = 7L,
) {
    private val random = Random(seed)

    fun probes(
        count: Int,
        outage: Boolean = false,
        degraded: Boolean = false,
    ): List<Double?> =
        List(count) {
            when {
                outage -> null
                degraded && random.nextDouble() < 0.15 -> null
                degraded -> 180.0 + random.nextDouble() * 120
                else -> 18.0 + random.nextDouble() * 12
            }
        }
}
