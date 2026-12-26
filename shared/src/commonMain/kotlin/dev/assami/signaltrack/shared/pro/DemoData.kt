package dev.assami.signaltrack.shared.pro

import dev.assami.signaltrack.core.lab.Anomalies
import dev.assami.signaltrack.core.lab.Anomaly
import dev.assami.signaltrack.core.lab.Sample

private const val MIN = 60_000L

/** Exemple affiché en mode démo : jamais enregistré. */
fun demoWorkspace(nowMs: Long): Workspace {
    fun result(
        id: String,
        name: String,
        average: Double,
        received: Double,
    ) = DeviceResult(id, name, average, 3.4, received, 2, 420)
    val keys = result("demo-1", "Clés (démo)", -58.0, 99.4)
    val headset = result("demo-2", "Casque (démo)", -64.0, 97.8)
    return Workspace(
        projects = listOf(Project("demo", "Audit Siège Paris")),
        activeProjectId = "demo",
        sites = listOf(Site("s1", "demo", "Siège Paris · R+2", "Bureaux denses"), Site("s2", "demo", "Entrepôt Nord", "Longue portée")),
        notes =
            listOf(
                Note("demo", nowMs - 40 * MIN, "Couloir R+2", "Porte coupe-feu fermée pendant le test"),
                Note("demo", nowMs - 200 * MIN, "Salle de réunion", "Interférence micro-ondes signalée"),
            ),
        campaigns =
            listOf(
                Campaign("c1", "demo", "s1", "Campagne #1", nowMs - 26 * 60 * MIN, 42 * MIN, 5, listOf(keys, headset)),
                Campaign("c2", "demo", "s1", "Campagne #2", nowMs - 90 * MIN, 55 * MIN, 10, listOf(keys.copy(average = -61.0))),
            ),
        floors =
            listOf(
                Floor(
                    "R+2",
                    "s1",
                    listOf(PlanPoint(0.2f, 0.2f, -52), PlanPoint(0.45f, 0.3f, -58), PlanPoint(0.7f, 0.2f, -74), PlanPoint(0.3f, 0.55f, -64)),
                    listOf(AccessPointPin(0.12f, 0.1f, "AP-1"), AccessPointPin(0.6f, 0.45f, "AP-2")),
                ),
            ),
    )
}

/** Écarts d'exemple, calculés par les mêmes règles que les vrais relevés. */
fun demoAnomalies(
    nowMs: Long,
    lineName: String,
): List<Anomaly> {
    val signal = (0 until 90).map { Sample(nowMs - (90 - it) * MIN, if (it in 50..68) -79.0 else -62.0) }
    val latency = (0 until 40).map { Sample(nowMs - (40 - it) * MIN, if (it in 30..33) 142.0 else 18.0) }
    return Anomalies.signal("Clés (démo)", signal) +
        Anomalies.latency(lineName, latency) +
        Anomalies.signal("Capteur salon (démo)", signal.take(4))
}
