package dev.assami.signaltrack.ui.i18n

import dev.assami.signaltrack.core.Msg

/** Catalogue des textes français et anglais (F-UX-05). */
object UiStrings {
    val googleSignInFailed = Msg("Connexion Google impossible", "Google sign-in failed")
    val stop = Msg("Arrêter", "Stop")
    val noTrackedDevice = Msg("Aucun appareil suivi", "No tracked device")
    val old = Msg("ancien", "old")
    val veryClose = Msg("Tout près", "Very close")
    val close = Msg("Proche", "Close")
    val far = Msg("Loin", "Far")

    fun minAgo(m: Any?) = Msg("il y a $m min", "$m min ago")

    fun hAgo(p0: Any?) = Msg("il y a $p0 h", "$p0 h ago")

    val devices = Msg("Appareils", "Devices")
    val wiFi = Msg("Wi-Fi", "Wi-Fi")
    val activity = Msg("Suivi", "Tracking")
    val settings = Msg("Réglages", "Settings")
    val updateRequired = Msg("Mise à jour nécessaire", "Update required")
    val thisVersionIsNoLonger =
        Msg(
            "Cette version n'est plus prise en charge. Installez la dernière version pour continuer à synchroniser vos appareils.",
            "This version is no longer supported. Install the latest version to keep syncing your devices.",
        )
    val update = Msg("Mettre à jour", "Update")
    val nearby = Msg("Proche", "Nearby")
    val outOfRange = Msg("Hors de portée", "Out of range")
    val neverSeen = Msg("jamais vu", "never seen")
    val justNow = Msg("à l'instant", "just now")

    fun sAgo(s: Any?) = Msg("il y a $s s", "${s}s ago")

    fun minAgo2(p0: Any?) = Msg("il y a $p0 min", "$p0 min ago")

    fun dAgo(p0: Any?) = Msg("il y a $p0 j", "$p0 d ago")

    val underAMinute = Msg("moins d'une minute", "under a minute")
    val unknownDeviceNearby = Msg("Appareil inconnu à proximité", "Unknown device nearby")

    fun aBluetoothDeviceSeemsTo(
        p0: Any?,
        p1: Any?,
        p2: Any?,
    ) = Msg(
        "Un appareil Bluetooth$p0 semble vous suivre depuis $p1 min, à travers plusieurs lieux.",
        "A Bluetooth device$p2 seems to have followed you for $p1 min, across several places.",
    )

    val ifYouDonTRecognise =
        Msg(
            "Si vous ne le reconnaissez pas, cherchez-le dans vos affaires ou votre véhicule. En cas de danger, contactez le 17 (ou le 112).",
            "If you don't recognise it, look for it in your belongings or vehicle. If you feel in danger, call emergency services (112).",
        )
    val limitsADeviceThatChanges =
        Msg(
            "Limites : un appareil qui change d'adresse peut passer inaperçu. Des faux positifs sont possibles (voisin de trajet, objet d'un proche). Ce n'est pas une protection garantie.",
            "Limits: a device that changes its address may go unnoticed. False alarms are possible (fellow traveller, a friend's item). This is not guaranteed protection.",
        )
    val itSMine = Msg("C'est à moi", "It's mine")
    val ignore = Msg("Ignorer", "Ignore")

    fun knownOrIgnoredDevices(p0: Any?) = Msg("Appareils connus ou ignorés ($p0)", "Known or ignored devices ($p0)")

    val known = Msg("connu", "known")
    val ignored = Msg("ignoré", "ignored")
    val remove = Msg("Retirer", "Remove")
    val all = Msg("Tout", "All")
    val connection = Msg("Connexion", "Connection")
    val sentinels = Msg("Sentinelles", "Sentinels")
    val allTime = Msg("Toute la période", "All time")
    val s7days = Msg("7 jours", "7 days")
    val s30days = Msg("30 jours", "30 days")
    val allDevices = Msg("Tous les appareils", "All devices")
    val exportSelection = Msg("Exporter la sélection", "Export selection")
    val nothingToReport = Msg("Rien à signaler", "Nothing to report")
    val lossesReturnsOutagesAndAlerts =
        Msg("Les pertes, retours, coupures et alertes apparaîtront ici.", "Losses, returns, outages and alerts will appear here.")
    val aDevice = Msg("Un appareil", "A device")

    fun isOutOfRange(n: Any?) = Msg("$n est hors de portée", "$n is out of range")

    fun isBack(n: Any?) = Msg("$n est de retour", "$n is back")

    fun isMovingAwayDbm(
        n: Any?,
        p1: Any?,
    ) = Msg("$n s'éloigne ($p1 dBm)", "$n is moving away ($p1 dBm)")

    val aSentinelStoppedResponding = Msg("Une sentinelle ne répond plus", "A sentinel stopped responding")

    fun lowBattery(
        p0: Any?,
        p1: Any?,
        p2: Any?,
    ) = Msg("Batterie faible : $p0 ($p1 %)", "Low battery: $p2 ($p1 %)")

    fun wiFi2(
        p0: Any?,
        p1: Any?,
    ) = Msg("Wi-Fi : $p0 → $p1", "Wi-Fi: $p0 → $p1")

    val connectionOutage = Msg("Coupure de connexion", "Connection outage")
    val connectionRestored = Msg("Connexion rétablie", "Connection restored")
    val unknownDeviceFollowingYou = Msg("Appareil inconnu qui vous suit", "Unknown device following you")
    val compareTwoSessions = Msg("Comparer deux sessions", "Compare two sessions")
    val pickTwoSessionsTheOlder =
        Msg("Choisissez deux sessions : la plus ancienne en A, la plus récente en B.", "Pick two sessions: the older as A, the newer as B.")
    val atLeastTwoMeasurementSessions =
        Msg("Il faut au moins deux sessions de mesure sur les 7 derniers jours.", "At least two measurement sessions in the last 7 days are needed.")
    val readings = Msg("mesures", "readings")
    val result = Msg("Résultat", "Result")
    val solidLineBDashedA = Msg("Trait plein : B. Pointillés : A.", "Solid line: B. Dashed: A.")
    val averageDifference = Msg("Écart moyen", "Average difference")
    val stability = Msg("Stabilité", "Stability")
    val back = Msg("Retour", "Back")
    val device = Msg("Appareil", "Device")
    val thisDeviceIsNoLonger = Msg("Cet appareil n'est plus suivi.", "This device is no longer tracked.")
    val rename = Msg("Renommer", "Rename")
    val lastSeen = Msg("Vu pour la dernière fois ", "Last seen ")
    val findTheDevice = Msg("Chercher l'appareil", "Find the device")
    val walkAroundTheBarFills =
        Msg(
            "Déplacez-vous : la barre se remplit quand vous vous rapprochez. L'écran reste allumé.",
            "Walk around: the bar fills up as you get closer. The screen stays on.",
        )
    val startSearching = Msg("Commencer la recherche", "Start searching")
    val noSignalTryAnotherRoom = Msg("Aucun signal… essayez une autre pièce", "No signal… try another room")
    val warmerKeepGoingThisWay = Msg("Plus chaud ! Continuez dans cette direction", "Warmer! Keep going this way")
    val colderTurnAround = Msg("Plus froid… faites demi-tour", "Colder… turn around")
    val steadyTurnAroundSlowly = Msg("Stable : tournez-vous lentement", "Steady: turn around slowly")
    val sound = Msg("Son", "Sound")
    val vibration = Msg("Vibration", "Vibration")
    val foundIt = Msg("J'ai trouvé", "Found it")
    val whereIsIt = Msg("Où est-il ?", "Where is it?")
    val likelyRoom = Msg("Pièce probable", "Likely room")
    val confidence = Msg("Confiance", "Confidence")
    val high = Msg("élevée", "high")
    val medium = Msg("moyenne", "medium")
    val low = Msg("faible", "low")
    val lastDetection = Msg("Dernière détection", "Last detection")
    val signal = Msg("Signal", "Signal")
    val s7d = Msg("7 j", "7 d")
    val theChartAppearsWithThe = Msg("La courbe apparaît dès les premières mesures.", "The chart appears with the first readings.")
    val average = Msg("Moyenne", "Average")
    val verySteady = Msg("très stable", "very steady")
    val variable = Msg("variable", "variable")
    val unsteady = Msg("instable", "unsteady")
    val rawStdDev = Msg("Écart-type brut", "Raw std dev")
    val smoothedStdDev = Msg("Écart-type lissé", "Smoothed std dev")
    val alerts = Msg("Alertes", "Alerts")
    val warnMeIfILeave = Msg("Prévenir si je l'oublie", "Warn me if I leave it")
    val notificationWhenTheDeviceIs = Msg("Notification quand l'appareil n'est plus détecté.", "Notification when the device is no longer detected.")
    val after = Msg("Après", "After")
    val warnMeWhenItMoves = Msg("Prévenir quand il s'éloigne", "Warn me when it moves away")
    val notificationWhenTheSignalDrops = Msg("Notification quand le signal passe sous un seuil.", "Notification when the signal drops below a threshold.")
    val threshold = Msg("Seuil", "Threshold")

    fun quietHoursSilentAlerts(
        p0: Any?,
        p1: Any?,
    ) = Msg("Heures calmes : $p0 – $p1 (alertes silencieuses)", "Quiet hours: $p0 – $p1 (silent alerts)")

    val tools = Msg("Outils", "Tools")
    val readBattery = Msg("Lire la batterie", "Read battery")
    val reading = Msg("Lecture…", "Reading…")
    val ifTheDeviceSharesIt = Msg("Si l'appareil la partage (service Batterie Bluetooth)", "If the device shares it (Bluetooth Battery service)")
    val thisDeviceDoesNotShare = Msg("Cet appareil ne partage pas sa batterie.", "This device does not share its battery.")
    val calibrateAt1Metre = Msg("Calibrer à 1 mètre", "Calibrate at 1 metre")

    fun referenceDbm(it: Any?) = Msg("Référence : $it dBm", "Reference: $it dBm")

    val improvesDisplayedDistances = Msg("Améliore les distances affichées", "Improves displayed distances")
    val beforeAfterMovingTheRouter = Msg("Avant / après un déplacement de la box, par exemple", "Before / after moving the router, for example")
    val latestSentinelDetections = Msg("Dernières détections par les sentinelles", "Latest sentinel detections")
    val sentinel = Msg("Sentinelle", "Sentinel")
    val notes = Msg("Notes", "Notes")
    val eGLeftInThe = Msg("Ex. posé dans l'entrée", "E.g. left in the hallway")
    val add = Msg("Ajouter", "Add")
    val edit = Msg("Modifier", "Edit")
    val delete = Msg("Supprimer", "Delete")
    val exportReadings = Msg("Exporter les mesures", "Export readings")
    val thePeriodSelectedAboveThe =
        Msg("La période choisie au-dessus de la courbe, au format de votre choix.", "The period selected above the chart, in the format you choose.")
    val temporaryShareLinkPdfReport = Msg("Lien de partage temporaire (rapport PDF)", "Temporary share link (PDF report)")
    val signInToCreateA = Msg("Connectez-vous pour créer un lien.", "Sign in to create a link.")
    val savedToYourPrivateStorage = Msg("Sauvegardé dans votre espace privé", "Saved to your private storage")
    val backUp = Msg("Sauvegarder ", "Back up ")
    val createLink = Msg("Créer le lien", "Create link")
    val showActiveLinks = Msg("Voir les liens actifs", "Show active links")
    val noActiveLink = Msg("Aucun lien actif.", "No active link.")
    val expires = Msg("Expire le ", "Expires ")
    val linkRevoked = Msg("Lien révoqué", "Link revoked")
    val revoke = Msg("Révoquer", "Revoke")
    val stopTrackingThisDevice = Msg("Ne plus suivre cet appareil", "Stop tracking this device")
    val localModeNoDataIs = Msg("Mode local : aucune donnée n'est envoyée.", "Local mode: no data is sent.")
    val editNote = Msg("Modifier la note", "Edit note")
    val save = Msg("Enregistrer", "Save")
    val cancel = Msg("Annuler", "Cancel")
    val share = Msg("Partager", "Share")

    fun calibrationSavedDbmAt1(p0: Any?) = Msg("Calibration enregistrée ($p0 dBm à 1 m)", "Calibration saved ($p0 dBm at 1 m)")

    val stopTracking = Msg("Ne plus suivre ?", "Stop tracking?")
    val thisDeviceSAlertsWill =
        Msg(
            "Les alertes de cet appareil seront supprimées. Son historique reste disponible jusqu'à la fin de la durée de conservation.",
            "This device's alerts will be removed. Its history stays available until the end of the retention period.",
        )
    val stopTracking2 = Msg("Ne plus suivre", "Stop tracking")
    val placeTheDevice1Metre =
        Msg(
            "Posez l'appareil à 1 mètre du téléphone, sans obstacle, puis ne bougez plus pendant 15 secondes.",
            "Place the device 1 metre from the phone, with nothing in between, then stay still for 15 seconds.",
        )

    fun readings2(p0: Any?) = Msg("$p0 mesures", "$p0 readings")

    val start = Msg("Démarrer", "Start")
    val myDevices = Msg("Mes appareils", "My devices")
    val demoModeSimulatedSignals = Msg("Mode démo : signaux simulés.", "Demo mode: simulated signals.")
    val exit = Msg("Quitter", "Exit")
    val bluetoothIsNotAllowedDevices =
        Msg("Le Bluetooth n'est pas autorisé : impossible de détecter vos appareils.", "Bluetooth is not allowed: devices cannot be detected.")
    val allow = Msg("Autoriser", "Allow")
    val bluetoothIsOffTurnIt = Msg("Le Bluetooth est désactivé. Activez-le dans les réglages rapides.", "Bluetooth is off. Turn it on in quick settings.")

    fun versionIsAvailable(v: Any?) = Msg("La version $v est disponible.", "Version $v is available.")

    val addYourEarbudsWatchOr =
        Msg(
            "Ajoutez vos écouteurs, votre montre ou une balise pour savoir où ils sont et être prévenu en cas d'oubli.",
            "Add your earbuds, watch or tag to know where they are and be warned if you leave them.",
        )
    val addADevice = Msg("Ajouter un appareil", "Add a device")
    val tryDemoMode = Msg("Essayer le mode démo", "Try demo mode")
    val compareCurves = Msg("Comparer les courbes", "Compare curves")
    val seen = Msg("Vu ", "Seen ")
    val filters = Msg("Filtres", "Filters")
    val bringTheDeviceCloseTo =
        Msg("Approchez l'appareil du téléphone : il remonte en tête de liste.", "Bring the device close to the phone: it moves to the top.")
    val searchByName = Msg("Rechercher par nom", "Search by name")
    val name = Msg("Nom", "Name")
    val recent = Msg("Récents", "Recent")
    val hideUnnamedDevices = Msg("Masquer les appareils sans nom", "Hide unnamed devices")
    val inRangeOnly = Msg("Seulement à portée", "In range only")
    val minimumSignal = Msg("Signal minimal", "Minimum signal")
    val none = Msg("aucun", "none")
    val serviceShortUuidEG = Msg("Service (UUID court, ex. 180F)", "Service (short UUID, e.g. 180F)")
    val reset = Msg("Réinitialiser", "Reset")
    val searching = Msg("Recherche en cours…", "Searching…")
    val makeSureTheDeviceIs =
        Msg("Vérifiez que l'appareil est allumé et en mode visible (appairage).", "Make sure the device is on and discoverable (pairing mode).")
    val unnamedDevice = Msg("Appareil sans nom", "Unnamed device")
    val tracked = Msg("Déjà suivi", "Tracked")
    val track = Msg("Suivre", "Track")
    val nameTheDevice = Msg("Nommer l'appareil", "Name the device")
    val nameEGHouseKeys = Msg("Nom (ex. Clés de la maison)", "Name (e.g. House keys)")
    val coverageMap = Msg("Carte de couverture", "Coverage map")
    val standInARoomTap =
        Msg("Placez-vous dans une pièce, touchez le plan à cet endroit et nommez le point.", "Stand in a room, tap the plan there and name the point.")
    val exportImage = Msg("Exporter l'image", "Export image")
    val pointName = Msg("Nom du point", "Point name")
    val measureHere = Msg("Mesurer ici", "Measure here")
    val findYourBluetoothThings = Msg("Retrouvez vos objets Bluetooth", "Find your Bluetooth things")
    val earbudsWatchTagSmartKeys =
        Msg(
            "Écouteurs, montre, balise, clés connectées : voyez s'ils sont tout près, proches ou loin, et soyez prévenu si vous les oubliez.",
            "Earbuds, watch, tag, smart keys: see whether they are very close, nearby or far, and get warned if you leave them behind.",
        )
    val hotColdModeToFind = Msg("Mode « chaud / froid » pour chercher un objet", "Hot / cold mode to find an item")
    val wiFiDiagnosisAndConnection = Msg("Diagnostic Wi-Fi et surveillance de la connexion", "Wi-Fi diagnosis and connection monitoring")
    val leftBehindAlertsEvenThrough = Msg("Alertes d'oubli, même via un autre téléphone", "Left-behind alerts, even through another phone")
    val yourDataStaysYours = Msg("Vos données restent à vous", "Your data stays yours")
    val worksWithoutAnAccountEverything =
        Msg("Fonctionne sans compte : tout reste sur ce téléphone.", "Works without an account: everything stays on this phone.")
    val bluetoothAddressesAndRawReadings =
        Msg("Les adresses Bluetooth et mesures brutes ne quittent jamais le téléphone.", "Bluetooth addresses and raw readings never leave the phone.")
    val encryptedLocalDatabaseNoAds = Msg("Base locale chiffrée, aucune publicité, aucun traceur.", "Encrypted local database, no ads, no trackers.")
    val optionalAccountToSyncSeveral = Msg("Compte facultatif pour synchroniser plusieurs téléphones.", "Optional account to sync several phones.")
    val twoPermissionsAreEnough = Msg("Deux autorisations suffisent", "Two permissions are enough")
    val bluetooth = Msg("Bluetooth", "Bluetooth")
    val toDetectDevicesAroundYou =
        Msg("Pour détecter les appareils autour de vous. Aucune connexion n'est ouverte.", "To detect devices around you. No connection is opened.")
    val notifications = Msg("Notifications", "Notifications")
    val toWarnYouWhenAn =
        Msg("Pour vous prévenir quand un objet s'éloigne ou que la connexion tombe.", "To warn you when an item moves away or the connection drops.")
    val wiFiDetailsOptional = Msg("Détails Wi-Fi (facultatif)", "Wi-Fi details (optional)")
    val toShowTheNetworkName =
        Msg(
            "Pour afficher le nom du réseau. iOS ne donne pas la force du signal Wi-Fi aux applications.",
            "To show the network name. iOS does not give apps the Wi-Fi signal strength.",
        )
    val toShowTheNetworkName2 = Msg("Pour afficher le nom du réseau et les réseaux voisins.", "To show the network name and nearby networks.")
    val label_continue = Msg("Continuer", "Continue")
    val continueWithoutAccount = Msg("Continuer sans compte", "Continue without an account")
    val genericError = Msg("Erreur", "Error")
    val frequency = Msg("Fréquence", "Frequency")
    val s6ghzchannelusage = Msg("Occupation des canaux 6 GHz", "6 GHz channel usage")
    val economyScan = Msg("Mode économe", "Battery saver scan")
    val economyScanHelp =
        Msg("Scan 5 s sur 10 : moins de batterie, détection un peu plus lente.", "Scans 5 s out of 10: less battery, slightly slower detection.")
    val lowBatteryThreshold = Msg("Alerte batterie faible sous", "Low battery alert below")
    val minimum = Msg("Minimum", "Minimum")
    val maximum = Msg("Maximum", "Maximum")
    val presenceDuration = Msg("Durée de présence", "Time detected")
    val standardDeviation = Msg("Écart-type", "Standard deviation")
    val readingCount = Msg("Mesures", "Readings")
    val before = Msg("Avant", "Before")
    val after2 = Msg("Après", "After")
    val difference = Msg("Écart", "Change")
    val signalAndLatency = Msg("Signal Wi-Fi (pointillés) et latence sur la même chronologie", "Wi-Fi signal (dashed) and latency on the same timeline")
    val highlightedGoodSignal = Msg("Zones surlignées : bon signal mais latence élevée.", "Highlighted areas: good signal but high latency.")
    val tryWithoutADeviceDemo = Msg("Essayer sans appareil (mode démo)", "Try without a device (demo mode)")
    val granted = Msg("Autorisé", "Granted")
    val last10MinutesUpTo = Msg("10 dernières minutes, 5 appareils au plus.", "Last 10 minutes, up to 5 devices.")
    val deleteEverything = Msg("Tout supprimer ?", "Delete everything?")
    val trackedDevicesReadingsLogNotes =
        Msg(
            "Appareils suivis, mesures, journal, notes et réglages seront effacés de ce téléphone et, si la synchronisation est active, du serveur. C'est définitif.",
            "Tracked devices, readings, log, notes and settings will be erased from this phone and, if sync is on, from the server. This cannot be undone.",
        )
    val account = Msg("Compte", "Account")
    val localModeNoServerConfigured =
        Msg("Mode local : aucun serveur n'est configuré, tout reste sur ce téléphone.", "Local mode: no server configured, everything stays on this phone.")
    val signedIn = Msg("Connecté", "Signed in")
    val syncIsOff = Msg("Synchronisation désactivée", "Sync is off")
    val signIn = Msg("Se connecter", "Sign in")
    val optionalSyncsYourDevicesAnd =
        Msg("Facultatif : synchronise vos appareils et active les sentinelles", "Optional: syncs your devices and enables sentinels")
    val thisPhone = Msg("Ce téléphone", "This phone")
    val role = Msg("Rôle", "Role")
    val myPhone = Msg("Mon téléphone", "My phone")
    val thisPhoneStaysHomeAnd = Msg("Ce téléphone reste à la maison et prévient vos autres téléphones.", "This phone stays home and warns your other phones.")
    val youReceiveAlertsFromYour = Msg("Vous recevez les alertes de vos sentinelles.", "You receive alerts from your sentinels.")
    val sentinelsRooms = Msg("Sentinelles et pièces", "Sentinels & rooms")
    val whereYourThingsAreAt = Msg("Où sont vos objets dans la maison", "Where your things are at home")
    val notificationsAreOff = Msg("Les notifications sont désactivées.", "Notifications are off.")
    val turnOn = Msg("Activer", "Turn on")
    val discreetNotifications = Msg("Notifications discrètes", "Discreet notifications")
    val hidesDeviceNamesOnThe = Msg("Masque le nom des appareils sur l'écran verrouillé.", "Hides device names on the lock screen.")
    val quietHours = Msg("Heures calmes", "Quiet hours")
    val silentAlertsAtNightStill =
        Msg("Alertes silencieuses la nuit, toujours notées dans l'onglet Suivi.", "Silent alerts at night, still logged in Tracking.")
    val start2 = Msg("Début", "Start")
    val end = Msg("Fin", "End")
    val backupEMail = Msg("E-mail de secours", "Backup e-mail")
    val ifASentinelAlertIsn = Msg("Si une alerte de sentinelle n'est pas reçue en 2 minutes.", "If a sentinel alert isn't received within 2 minutes.")
    val signalMeasurement = Msg("Mesure du signal", "Signal measurement")
    val smoothing = Msg("Lissage", "Smoothing")
    val responsiveness = Msg("Réactivité", "Responsiveness")
    val fast = Msg("rapide", "fast")
    val balanced = Msg("équilibrée", "balanced")
    val steady = Msg("stable", "steady")
    val outOfRangeAfter = Msg("Hors de portée après", "Out of range after")
    val veryCloseThreshold = Msg("Seuil « tout près »", "“Very close” threshold")
    val closeThreshold = Msg("Seuil « proche »", "“Close” threshold")
    val signalAsAPercentage = Msg("Signal en pourcentage", "Signal as a percentage")
    val insteadOfDbm = Msg("Au lieu des dBm.", "Instead of dBm.")
    val defaultAlertThreshold = Msg("Seuil d'alerte par défaut", "Default alert threshold")
    val defaultLossDelay = Msg("Délai de perte par défaut", "Default loss delay")
    val connectionQuality = Msg("Qualité de connexion", "Connection quality")
    val goodEveryValueMeetsThe =
        Msg(
            "« Bon » : toutes les valeurs atteignent le seuil bon. « Mauvais » : une seule dépasse le seuil mauvais.",
            "“Good”: every value meets the good threshold. “Poor”: any value crosses the poor threshold.",
        )
    val goodLatencyUpTo = Msg("Latence « bon » jusqu'à", "“Good” latency up to")
    val poorLatencyAbove = Msg("Latence « mauvais » au-delà de", "“Poor” latency above")
    val goodLossUpTo = Msg("Perte « bon » jusqu'à", "“Good” loss up to")
    val poorLossAbove = Msg("Perte « mauvais » au-delà de", "“Poor” loss above")
    val goodSignalFrom = Msg("Signal « bon » à partir de", "“Good” signal from")
    val poorSignalBelow = Msg("Signal « mauvais » sous", "“Poor” signal below")
    val privacy = Msg("Confidentialité", "Privacy")
    val unknownDeviceAlert = Msg("Alerte d'appareil inconnu", "Unknown device alert")
    val warnsIfAnUnknownBluetooth =
        Msg(
            "Prévient si un appareil Bluetooth inconnu semble vous suivre. Analyse locale uniquement.",
            "Warns if an unknown Bluetooth device seems to follow you. Local analysis only.",
        )
    val alertAfter = Msg("Alerter après", "Alert after")
    val andAfterPlaceChanges = Msg("Et après des changements de lieu", "And after place changes")
    val keepReadings = Msg("Conserver les mesures", "Keep readings")

    fun days(p0: Any?) = Msg("$p0 jours", "$p0 days")

    val deleteAllMyData = Msg("Supprimer toutes mes données", "Delete all my data")
    val display = Msg("Affichage", "Display")
    val auto = Msg("Auto", "Auto")
    val light = Msg("Clair", "Light")
    val dark = Msg("Sombre", "Dark")
    val phoneLanguage = Msg("Langue du téléphone", "Phone language")
    val demoMode = Msg("Mode démo", "Demo mode")
    val simulatedSignalsToExploreThe = Msg("Signaux simulés pour découvrir l'application.", "Simulated signals to explore the app.")
    val about = Msg("À propos", "About")
    val version = Msg("Version", "Version")
    val privacyPolicy = Msg("Politique de confidentialité", "Privacy policy")
    val termsOfUse = Msg("Conditions d'utilisation", "Terms of use")
    val openSourceLicences = Msg("Licences open source", "Open source licences")
    val deleteMyAccountOnThe = Msg("Supprimer mon compte depuis le web", "Delete my account on the web")
    val synced = Msg("Synchronisé ", "Synced ")
    val syncing = Msg("Synchronisation…", "Syncing…")
    val syncFailedRetryingSoon = Msg("Échec de synchronisation, nouvel essai bientôt", "Sync failed, retrying soon")
    val waitingToSync = Msg("En attente de synchronisation", "Waiting to sync")
    val noServerConfiguredForThis = Msg("Aucun serveur configuré pour cette version.", "No server configured for this build.")
    val eMail = Msg("E-mail", "E-mail")
    val signIn2 = Msg("Connexion", "Sign-in")
    val sync = Msg("Synchronisation", "Sync")
    val off = Msg("Désactivée", "Off")
    val syncNow = Msg("Synchroniser maintenant", "Sync now")

    fun link(label: Any?) = Msg("Associer $label", "Link $label")

    fun unlink(label: Any?) = Msg("Dissocier $label", "Unlink $label")

    val sentToYourServerIf =
        Msg(
            "Données envoyées à votre serveur si vous l'activez : noms et empreintes des appareils suivis (jamais leur adresse Bluetooth), règles d'alerte, journal, notes, résumés par minute du signal, mesures de ligne, réglages, liste de vos téléphones.",
            "Sent to your server if you turn it on: names and fingerprints of tracked devices (never their Bluetooth address), alert rules, activity log, notes, per-minute signal summaries, line measurements, settings, your phone list.",
        )
    val syncMyData = Msg("Synchroniser mes données", "Sync my data")
    val youCanTurnItOff = Msg("Vous pouvez la désactiver à tout moment.", "You can turn it off at any time.")
    val signOut = Msg("Se déconnecter", "Sign out")
    val deleteMyAccount = Msg("Supprimer mon compte", "Delete my account")
    val anAccountSyncsYourDevices =
        Msg(
            "Un compte permet de retrouver vos appareils sur tous vos téléphones et d'utiliser les sentinelles.",
            "An account syncs your devices across phones and enables sentinels.",
        )
    val continueWithApple = Msg("Continuer avec Apple", "Continue with Apple")
    val continueWithGoogle = Msg("Continuer avec Google", "Continue with Google")
    val or = Msg("ou", "or")
    val password = Msg("Mot de passe", "Password")
    val createMyAccount = Msg("Créer mon compte", "Create my account")
    val checkYourEMailTo = Msg("Vérifiez vos e-mails pour confirmer le compte.", "Check your e-mail to confirm the account.")
    val iAlreadyHaveAnAccount = Msg("J'ai déjà un compte", "I already have an account")
    val createAnAccount = Msg("Créer un compte", "Create an account")
    val signInLinkSentBy = Msg("Lien de connexion envoyé par e-mail", "Sign-in link sent by e-mail")
    val eMailMeASign = Msg("Recevoir un lien de connexion", "E-mail me a sign-in link")
    val forgotPassword = Msg("Mot de passe oublié", "Forgot password")
    val newPassword = Msg("Nouveau mot de passe", "New password")

    fun enterTheCodeSentTo(email: Any?) = Msg("Saisissez le code envoyé à $email.", "Enter the code sent to $email.")

    val code = Msg("Code", "Code")
    val passwordChanged = Msg("Mot de passe modifié.", "Password changed.")
    val confirm = Msg("Valider", "Confirm")
    val keepTheDataOnThis =
        Msg(
            "Garder les données sur ce téléphone ? Elles restent sur le serveur dans tous les cas.",
            "Keep the data on this phone? It stays on the server either way.",
        )
    val keep = Msg("Garder", "Keep")
    val eraseThisPhone = Msg("Effacer ce téléphone", "Erase this phone")
    val delete2 = Msg("SUPPRIMER", "DELETE")
    val deleteTheAccount = Msg("Supprimer le compte ?", "Delete the account?")
    val allYourDataWillBe =
        Msg(
            "Toutes vos données seront effacées du serveur et de ce téléphone. C'est définitif.",
            "All your data will be erased from the server and this phone. This cannot be undone.",
        )
    val loginDeletedUnlessShared =
        Msg(
            "Votre identifiant de connexion (e-mail) est supprimé aussi, sauf s'il sert à un autre service du même serveur.",
            "Your login (e-mail) is also deleted, unless another service on the same server uses it.",
        )
    val googleAccountAlsoRemoveSignaltrack =
        Msg(
            "Compte Google : retirez aussi l'accès de SignalTrack sur myaccount.google.com/permissions.",
            "Google account: also remove SignalTrack's access at myaccount.google.com/permissions.",
        )

    fun type(word: Any?) = Msg("Tapez $word", "Type $word")

    val aSentinelIsAPhone =
        Msg(
            "Une sentinelle est un téléphone ou une tablette qui reste à la maison, branché. Il surveille vos objets et prévient vos autres téléphones.",
            "A sentinel is a phone or tablet that stays home, plugged in. It watches your things and warns your other phones.",
        )
    val signInWithTheSame =
        Msg(
            "Connectez-vous avec le même compte et activez la synchronisation sur chaque téléphone.",
            "Sign in with the same account and turn on sync on each phone.",
        )
    val sentinelServices = Msg("Services de sentinelle", "Sentinel services")
    val allowsSendingTheNotificationToken =
        Msg(
            "Autorise l'envoi du jeton de notification, du signal de présence et des événements. Nécessaire pour recevoir les alertes.",
            "Allows sending the notification token, heartbeat and events. Required to receive alerts.",
        )
    val useAsASentinel = Msg("Utiliser comme sentinelle", "Use as a sentinel")
    val roomEGLivingRoom = Msg("Pièce (ex. Salon)", "Room (e.g. Living room)")
    val saveRoom = Msg("Enregistrer la pièce", "Save room")
    val allowSignaltrackToIgnoreBattery =
        Msg(
            "Autorisez SignalTrack à ignorer l'optimisation de batterie, et laissez le téléphone branché. Sur certaines marques, activez aussi le démarrage automatique.",
            "Allow SignalTrack to ignore battery optimisation and keep the phone plugged in. On some brands, also enable auto-start.",
        )
    val ignoreBatteryOptimisation = Msg("Ignorer l'optimisation de batterie", "Ignore battery optimisation")
    val heartbeatEvery = Msg("Signal de présence toutes les", "Heartbeat every")
    val resendAnUnseenAlertAfter = Msg("Relancer une alerte non vue après", "Resend an unseen alert after")
    val never = Msg("Jamais", "Never")
    val quietPeriod = Msg("Plage sans surveillance", "Quiet period")
    val sentinelsSendNoAlertDuring = Msg("Les sentinelles n'envoient aucune alerte pendant cette plage.", "Sentinels send no alert during this period.")
    val from = Msg("Début", "From")
    val to = Msg("Fin", "To")
    val lastHeartbeat = Msg("Dernier signal envoyé", "Last heartbeat")
    val alertsWaitingToSend = Msg("Alertes en attente d'envoi", "Alerts waiting to send")
    val onIphoneTheSentinelMust =
        Msg(
            "Sur iPhone, la sentinelle doit rester ouverte, branchée, écran allumé. Manque : ",
            "On iPhone the sentinel must stay open, plugged in, screen on. Missing: ",
        )
    val allowBackgroundActivityForContinuous =
        Msg("Autorisez l'exécution en arrière-plan pour une surveillance continue.", "Allow background activity for continuous monitoring.")
    val yourPhones = Msg("Vos téléphones", "Your phones")
    val thisOne = Msg(" (celui-ci)", " (this one)")
    val yourSentinels = Msg("Vos sentinelles", "Your sentinels")
    val noSentinelYet = Msg("Aucune sentinelle pour l'instant.", "No sentinel yet.")
    val online = Msg("En ligne", "Online")
    val offlineSince = Msg("Hors ligne depuis ", "Offline since ")
    val neverSeen2 = Msg("Jamais vue", "Never seen")
    val improveRoomDetection = Msg("Améliorer la pièce détectée", "Improve room detection")
    val holdingATrackedItemStand =
        Msg(
            "Avec un objet suivi en main, placez-vous dans une pièce et indiquez-la : les sentinelles s'ajustent.",
            "Holding a tracked item, stand in a room and pick it: sentinels adjust.",
        )
    val thisPhoneWillSendThe =
        Msg(
            "Ce téléphone enverra au serveur son jeton de notification, un signal de présence (batterie, charge, version) et les événements de vos appareils suivis.",
            "This phone will send the server its notification token, a heartbeat (battery, charging, version) and events about your tracked devices.",
        )
    val iAgree = Msg("J'accepte", "I agree")
    val renamePhone = Msg("Renommer le téléphone", "Rename phone")
    val wiFiConnection = Msg("Wi-Fi et connexion", "Wi-Fi & connection")
    val wiFiNetwork = Msg("Réseau Wi-Fi", "Wi-Fi network")
    val noWiFiConnectedConnection =
        Msg(
            "Pas de Wi-Fi connecté. Les tests de connexion restent possibles en données mobiles.",
            "No Wi-Fi connected. Connection tests still work on mobile data.",
        )
    val iosDoesNotLetApps =
        Msg(
            "iOS ne permet pas aux applications de lire la force du signal Wi-Fi. La qualité est mesurée par des tests de connexion.",
            "iOS does not let apps read Wi-Fi signal strength. Quality is measured with connection tests.",
        )
    val unavailableIosLimit = Msg("indisponible (limite d'iOS)", "unavailable (iOS limit)")
    val unavailableLocationPermission = Msg("indisponible (permission de localisation)", "unavailable (location permission)")
    val unavailableNotProvidedByAndroid = Msg("indisponible (non fourni par Android)", "unavailable (not provided by Android)")
    val nameSsid = Msg("Nom (SSID)", "Name (SSID)")
    val band = Msg("Bande", "Band")
    val channel = Msg("Canal", "Channel")
    val linkSpeed = Msg("Débit du lien", "Link speed")
    val showTheNetworkName = Msg("Afficher le nom du réseau", "Show the network name")
    val measureSignalRoomByRoom = Msg("Mesurez le signal pièce par pièce", "Measure signal room by room")
    val troubleshootingAssistant = Msg("Assistant de dépannage", "Troubleshooting assistant")

    fun aTestOfAboutSeconds(p0: Any?) =
        Msg(
            "Un test d'environ $p0 secondes mesure la latence et les pertes, puis propose des actions simples.",
            "A test of about $p0 seconds measures latency and loss, then suggests simple actions.",
        )

    val measureAgain = Msg("Mesurer à nouveau", "Measure again")
    val diagnoseMyConnection = Msg("Diagnostiquer ma connexion", "Diagnose my connection")
    val endComparison = Msg("Terminer la comparaison", "End comparison")
    val medianLatency = Msg("Latence médiane", "Median latency")
    val loss = Msg("Pertes", "Loss")
    val jitter = Msg("Gigue", "Jitter")
    val latencyMinMax = Msg("Latence min / max", "Latency min / max")
    val offlineTestNotPossible = Msg("Hors ligne : test impossible.", "Offline: test not possible.")
    val iLlTryThis = Msg("J'essaie ce conseil", "I'll try this")
    val theAppNeverChangesYour = Msg("L'application ne modifie jamais votre box.", "The app never changes your router.")
    val s24ghzchannelusage = Msg("Occupation des canaux 2,4 GHz", "2.4 GHz channel usage")

    fun leastCrowdedChannel(it: Any?) = Msg("Canal le moins encombré : $it", "Least crowded channel: $it")

    val androidLimitsScanFrequencyShowing =
        Msg("Android limite la fréquence des scans : résultats du dernier scan.", "Android limits scan frequency: showing the last results.")
    val s5ghzchannelusage = Msg("Occupation des canaux 5 GHz", "5 GHz channel usage")
    val nearbyNetworks = Msg("Réseaux voisins", "Nearby networks")
    val hiddenNetwork = Msg("(réseau masqué)", "(hidden network)")
    val channel2 = Msg("canal", "channel")
    val monitorMyConnection = Msg("Surveiller ma connexion", "Monitor my connection")
    val automaticTests = Msg("Tests automatiques", "Automatic tests")
    val spotsOutagesAndSlowdownsEven =
        Msg("Repère les coupures et les ralentissements, même en arrière-plan.", "Spots outages and slowdowns, even in the background.")

    fun estimatedUsageMbPerMonth(p0: Any?) = Msg("Consommation estimée : $p0 Mo par mois.", "Estimated usage: $p0 MB per month.")

    val onIphoneIosDecidesWhen = Msg("Sur iPhone, iOS décide du moment exact des tests en arrière-plan.", "On iPhone, iOS decides when background tests run.")
    val probesPerDiagnosis = Msg("Sondes par diagnostic", "Probes per diagnosis")
    val targetEmptyYourServer = Msg("Cible (vide : votre serveur)", "Target (empty: your server)")
    val saveTarget = Msg("Enregistrer la cible", "Save target")
    val controlTargetEmpty11 = Msg("Cible de contrôle (vide : 1.1.1.1)", "Control target (empty: 1.1.1.1)")
    val saveControlTarget = Msg("Enregistrer la cible de contrôle", "Save control target")
    val alertAfterAnOutageOf = Msg("Alerte après une coupure d'au moins :", "Alert after an outage of at least:")
    val alsoTestOnMobileData = Msg("Tester aussi en données mobiles", "Also test on mobile data")

    fun slowdownLossAboveOrLatency(
        p0: Any?,
        p1: Any?,
    ) = Msg("Ralentissement : pertes au-dessus de $p0 % ou latence $p1× la normale.", "Slowdown: loss above $p0% or latency $p1× normal.")

    val s50mbmonthlycapreached = Msg("Plafond mensuel de 50 Mo atteint : tests automatiques suspendus.", "50 MB monthly cap reached: automatic tests paused.")
    val outageOngoingFor = Msg("Coupure en cours depuis ", "Outage ongoing for ")
    val lastTest = Msg("Dernier test", "Last test")
    val good = Msg("bonne", "good")
    val fair = Msg("moyenne", "fair")
    val poor = Msg("mauvaise", "poor")
    val testNow = Msg("Tester maintenant", "Test now")
    val stabilityReport = Msg("Rapport de stabilité", "Stability report")
    val availabilityOutagesLatency = Msg("Disponibilité, coupures, latence", "Availability, outages, latency")
    val wiFiUnavailable = Msg("Wi-Fi indisponible", "Wi-Fi unavailable")
    val excellent = Msg("excellent", "excellent")
    val good2 = Msg("bon", "good")
    val fair2 = Msg("moyen", "fair")
    val weak = Msg("faible", "weak")
    val connectionStability = Msg("Stabilité de la connexion", "Connection stability")
    val noReadingsYet = Msg("Pas encore de mesures", "No readings yet")
    val turnOnMonitoringOrRun = Msg("Activez la surveillance ou lancez un test depuis l'onglet Wi-Fi.", "Turn on monitoring or run a test from the Wi-Fi tab.")
    val availability = Msg("de disponibilité", "availability")
    val measurementCoverage = Msg("Couverture des mesures", "Measurement coverage")
    val outages = Msg("Coupures", "Outages")
    val slowdowns = Msg("Ralentissements", "Slowdowns")
    val latency95thPct = Msg("Latence (95 %)", "Latency (95th pct)")
    val worstEpisode = Msg("Pire épisode", "Worst episode")
    val latencyMs = Msg("Latence (ms)", "Latency (ms)")
    val wiFiSignalAtThe = Msg("Signal Wi-Fi aux mêmes instants", "Wi-Fi signal at the same moments")

    fun readingsWithGoodSignalBut(odd: Any?) =
        Msg(
            "$odd mesures avec un bon signal mais une latence élevée : le Wi-Fi n'est pas en cause.",
            "$odd readings with good signal but high latency: Wi-Fi is not the cause.",
        )

    val exportAsPdf = Msg("Exporter en PDF", "Export as PDF")
    val outage = Msg("Coupure", "Outage")
    val slowdown = Msg("Ralentissement", "Slowdown")
    val ongoing = Msg(" · en cours", " · ongoing")
    val periodsWithoutReadingsPhoneOff =
        Msg(
            "Les périodes sans mesure (téléphone éteint, tests reportés) ne sont pas comptées comme des coupures.",
            "Periods without readings (phone off, postponed tests) are not counted as outages.",
        )

    fun quotedName(name: Any?) = Msg(" « $name »", " \"${name}\"")

    val sentinelInSentence = Msg("sentinelle", "sentinel")
    val minimumGapBetweenRooms = Msg("Écart minimal entre deux pièces", "Minimum gap between rooms")

    fun accuracyBeforeAfter(
        n: Any?,
        before: Any?,
        after: Any?,
    ) = Msg(
        "Précision sur $n relevés confirmés : $before avant étalonnage, $after après.",
        "Accuracy over $n confirmed readings: $before before calibration, $after after.",
    )

    val confirmOwnership = Msg("Cet appareil est à moi, ou son propriétaire est d'accord.", "This device is mine, or its owner agrees.")
    val shareWarning =
        Msg(
            "Le fichier contient vos mesures et les noms que vous avez donnés. Une fois partagé, il échappe à votre contrôle.",
            "The file contains your readings and the names you chose. Once shared, it is out of your control.",
        )
    val diagnostics = Msg("Diagnostic", "Diagnostics")
    val platformName = Msg("Plateforme", "Platform")
    val allowed = Msg("Autorisé", "Allowed")
    val refused = Msg("Non autorisé", "Not allowed")
    val wiFiConnected = Msg("Connecté", "Connected")
    val wiFiNotConnected = Msg("Non connecté ou illisible", "Not connected or unreadable")
    val exportDiagnostics = Msg("Exporter le diagnostic", "Export diagnostics")
    val roomUndetermined = Msg("Pièce indéterminée", "Room undetermined")
    val roomHelp =
        Msg(
            "Estimation à partir de la force du signal vu par vos sentinelles, et non une position exacte.",
            "Estimated from the signal strength your sentinels see; not an exact location.",
        )
    val iosForegroundOnly =
        Msg(
            "Sur iPhone, le suivi continu n'est garanti que lorsque l'application est au premier plan.",
            "On iPhone, continuous tracking is only guaranteed while the app is in the foreground.",
        )

    fun lastSeenBySentinel(
        time: Any?,
        name: Any?,
    ) = Msg("Vu $time par $name", "Seen $time by $name")
}
