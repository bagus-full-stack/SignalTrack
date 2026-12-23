# Consommation de batterie (NF-04, NF-05)

**Aucune mesure sur appareil n'a encore été faite.** Ce document décrit ce que fait l'application et comment mesurer.

## Ce qui consomme

| Mode | Scan BLE |
|---|---|
| Normal | en continu tant que le suivi est actif |
| Mode économe (Réglages, Mesure du signal) | 5 s sur 10, soit environ la moitié du temps de radio |

Le mode économe peut retarder de 5 s une détection. La réduction réelle de consommation est à mesurer :
la radio n'est pas le seul poste (écran, service de premier plan, réseau).

## Protocole de mesure (Android)

1. Charger le téléphone de référence à 100 %, débrancher, fermer les autres applications.
2. `adb shell dumpsys batterystats --reset`, puis suivre un appareil pendant 1 h, écran allumé.
3. `adb shell dumpsys batterystats dev.assami.signaltrack` : relever la part de l'application.
4. Recommencer en mode économe, puis écran éteint (cible NF-05 : moins de 5 % par heure).

## Résultats

| Appareil | Mode | Écran | % par heure |
|---|---|---|---|
| à remplir | | | |
