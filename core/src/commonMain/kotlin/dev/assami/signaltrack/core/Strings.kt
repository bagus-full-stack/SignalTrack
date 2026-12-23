package dev.assami.signaltrack.core

/** Un texte dans les deux langues. */
class Msg(
    val fr: String,
    val en: String,
)

/** Catalogue des textes français et anglais (F-UX-05). */
object CoreStrings {
    val aTrackedDevice = Msg("Un appareil suivi", "A tracked device")
    val weakSignal = Msg("Signal faible", "Weak signal")

    fun isMovingAwaySignalBelow(
        name: Any?,
        p1: Any?,
    ) = Msg("$name s'éloigne (signal sous $p1 dBm).", "$name is moving away (signal below $p1 dBm).")

    val deviceOutOfRange = Msg("Appareil hors de portée", "Device out of range")

    fun isNoLongerDetected(name: Any?) = Msg("$name n'est plus détecté.", "$name is no longer detected.")

    val deviceFound = Msg("Appareil retrouvé", "Device found")

    fun isBackInRange(name: Any?) = Msg("$name est de nouveau à portée.", "$name is back in range.")

    val notEnoughReadingsToConclude = Msg("Pas assez de mesures pour conclure.", "Not enough readings to conclude.")
    val mediumConfidence = Msg("certitude moyenne", "medium confidence")
    val lowConfidence = Msg("certitude faible", "low confidence")

    fun wiFiWasWeakOf(
        weak: Any?,
        p1: Any?,
    ) = Msg(
        "Le Wi-Fi était faible ($weak mesures sur $p1 sous -75 dBm) : le problème vient probablement du Wi-Fi.",
        "Wi-Fi was weak ($weak of $p1 readings below -75 dBm): the problem probably comes from Wi-Fi.",
    )

    fun wiFiChannel(list: Any?) = Msg("Canal Wi-Fi : $list.", "Wi-Fi channel: $list.")

    val theControlTargetAnsweredThe =
        Msg(
            "La cible de contrôle répondait : le problème vient probablement du serveur testé.",
            "The control target answered: the problem probably comes from the tested server.",
        )
    val readingsTakenOnTheMobile =
        Msg(
            "Mesures faites sur le réseau mobile : le problème vient probablement de ce réseau.",
            "Readings taken on the mobile network: the problem probably comes from that network.",
        )

    fun wiFiSignalDoesNot(p0: Any?) =
        Msg(
            "Le signal Wi-Fi n'explique pas l'épisode ($p0 mesures) : le problème vient probablement de la ligne.",
            "Wi-Fi signal does not explain it ($p0 readings): the problem probably comes from the line.",
        )

    val turnOnBluetooth = Msg("Activer le Bluetooth", "Turn on Bluetooth")
    val plugInThePhone = Msg("Brancher le téléphone", "Plug in the phone")
    val keepTheAppOpen = Msg("Garder l'application ouverte", "Keep the app open")
    val keepTheScreenOn = Msg("Laisser l'écran allumé", "Keep the screen on")

    fun signalIsDbBetterIn(p0: Any?) = Msg("Le signal est meilleur de $p0 dB dans la seconde session.", "Signal is $p0 dB better in the second session.")

    fun signalIsDbWorseIn(p0: Any?) = Msg("Le signal est moins bon de $p0 dB dans la seconde session.", "Signal is $p0 dB worse in the second session.")

    fun noSignificantSignalDifferenceDb(p0: Any?) =
        Msg("Pas de différence significative de signal (écart de $p0 dB).", "No significant signal difference ($p0 dB).")

    fun moveTheRouterToChannel(p0: Any?) = Msg("Passer le routeur sur le canal $p0", "Move the router to channel $p0")

    fun channelIsSharedWithNeighbouring(p0: Any?) =
        Msg(
            "Le canal $p0 est partagé avec des réseaux voisins. Le changement se fait dans les réglages de votre box.",
            "Channel $p0 is shared with neighbouring networks. Change it in your router settings.",
        )

    fun loadOnChannelChannelNetworks(
        p0: Any?,
        p1: Any?,
        p2: Any?,
        p3: Any?,
        p4: Any?,
    ) = Msg("Charge du canal $p0 : $p1 ; canal $p2 : $p3 ($p4 réseaux vus).", "Load on channel $p0: $p1; channel $p2: $p3 ($p4 networks seen).")

    val useThe5GhzBand = Msg("Utiliser la bande 5 GHz", "Use the 5 GHz band")
    val yourNetworkAlsoBroadcastsOn =
        Msg(
            "Votre réseau émet aussi en 5 GHz, généralement plus rapide et moins encombré à courte distance.",
            "Your network also broadcasts on 5 GHz, usually faster and less crowded at short range.",
        )

    fun sameNetworkSeenOn5(
        p0: Any?,
        p1: Any?,
    ) = Msg("Même réseau vu en 5 GHz à $p0 dBm (canal $p1).", "Same network seen on 5 GHz at $p0 dBm (channel $p1).")

    val moveThePhoneOrRouter = Msg("Rapprocher le téléphone ou le routeur", "Move the phone or router closer")
    val signalIsWeakHereA =
        Msg(
            "Le signal est faible à cet endroit. Un répéteur ou un point d'accès supplémentaire peut aussi aider.",
            "Signal is weak here. A repeater or extra access point may also help.",
        )

    fun measuredSignalDbmComfortThreshold(rssi: Any?) =
        Msg("Signal mesuré : $rssi dBm (seuil de confort : -70 dBm).", "Measured signal: $rssi dBm (comfort threshold: -70 dBm).")

    val checkTheRouterOrLine = Msg("Vérifier la box ou la ligne", "Check the router or line")
    val wiFiLooksFineBut =
        Msg(
            "Le Wi-Fi semble correct mais la connexion répond mal : le problème vient probablement de la box, du câble ou de l'opérateur.",
            "Wi-Fi looks fine but the connection responds badly: the router, cable or provider is the likely cause.",
        )
    val medianLatency = Msg("Latence médiane", "Median latency")
    val loss = Msg("perte", "loss")
    val noProblemDetected = Msg("Aucun problème détecté", "No problem detected")
    val availableReadingsAreWithinUsual = Msg("Les mesures disponibles sont dans les valeurs habituelles.", "Available readings are within usual values.")
    val wiFiSignalCannotBe = Msg("Signal Wi-Fi non mesurable sur cet appareil", "Wi-Fi signal cannot be measured on this device")

    fun latencyMsLoss(
        p0: Any?,
        p1: Any?,
    ) = Msg(", latence $p0 ms, perte $p1 %", ", latency $p0 ms, loss $p1 %")

    val latency = Msg("latence", "latency")
    val afterTheAction = Msg("Après l'action : ", "After the action: ")
    val demoKeys = Msg("Clés (démo)", "Keys (demo)")
    val demoHeadset = Msg("Casque (démo)", "Headset (demo)")
    val demoSensor = Msg("Capteur salon (démo)", "Living room sensor (demo)")
    val demoTag = Msg("Tag valise (démo)", "Suitcase tag (demo)")
    val calibrationNeedsSamples = Msg("Au moins 10 mesures sont nécessaires pour calibrer", "At least 10 readings are needed to calibrate")
}
