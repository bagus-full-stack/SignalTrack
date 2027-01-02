package dev.assami.signaltrack.core.signal

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Distance au centre, entre 0 et 1. Sert aussi à dessiner les zones de proximité. */
fun radarRadius(rssi: Double): Float = ((-30.0 - rssi) / 70.0).coerceIn(0.15, 1.0).toFloat()

/**
 * Place d'un appareil sur le radar, x et y entre -1 et 1, vous au centre.
 * La distance au centre suit le signal (-30 dBm au plus près, -100 au bord).
 * L'angle n'est PAS une direction : il vient de l'identifiant, pour que le point reste à sa place.
 */
fun radarPosition(
    id: String,
    rssi: Double,
): Pair<Float, Float> {
    val radius = radarRadius(rssi)
    val angle = id.hashCode().mod(360) * PI / 180.0
    return (radius * cos(angle)).toFloat() to (radius * sin(angle)).toFloat()
}
