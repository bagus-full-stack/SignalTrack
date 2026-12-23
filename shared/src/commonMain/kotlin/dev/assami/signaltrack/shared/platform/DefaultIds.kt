package dev.assami.signaltrack.shared.platform

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** UUID v4 aléatoires (générateur cryptographique de la plateforme). */
@OptIn(ExperimentalUuidApi::class)
class RandomIds : IdGenerator {
    override fun uuid(): String = Uuid.random().toString()
}

/** État du réseau fourni par la plateforme (ConnectivityManager / NWPathMonitor). */
interface NetworkStatus {
    fun type(): dev.assami.signaltrack.core.line.NetworkType

    fun isOnline(): Boolean
}
