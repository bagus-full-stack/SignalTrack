# Architecture

## Couches

```
composeApp (UI Compose commune + Android + framework iOS)
   │  lit des StateFlow, appelle des actions suspendues
shared (AppGraph : services, dépôts, synchronisation, ports plateforme)
   │  utilise la logique pure
core (Kotlin pur, testé sur JVM)
```

`AppGraph` assemble tout sans framework d'injection. La plateforme fournit `PlatformServices`
(horloge, scanner BLE, Wi-Fi, sondes réseau, notifications, Keychain / Keystore, partage, PDF,
widgets, planificateur, base locale, client Supabase). Les tests et le mode démo remplacent ces
ports par des doublures.

## Flux principaux

**Suivi.** `KableBleScanner` → `TrackingEngine.onAdvertisement` → `ScanRegistry` (lissage, proximité) →
`PresenceStateMachine` par appareil suivi → journal + notification locale (si une règle est active,
hors heures calmes) → écouteurs (`SentinelCoordinator`, `UnknownDeviceService`). Les mesures sont
échantillonnées à 1 par seconde et agrégées par minute ; seuls les agrégats partent au serveur.

**Synchronisation.** Chaque modification passe par `Repository` : écriture locale immédiate, puis
file d'envoi si un compte est connecté. `SyncEngine` envoie la file compactée par lots (RPC
`sync_push`), les agrégats et sondes (upsert RLS), puis reprend chaque table par curseur
`(updated_at, id)` (RPC `sync_pull`). Sans modification locale en attente, la version du serveur
fait foi ; sinon la plus récente gagne, horodatage local borné par l'heure du serveur.

**Sentinelle.** Un téléphone en rôle sentinelle envoie les pertes / retours à `sentinel-event`
(clé d'idempotence, file persistante hors ligne), un battement toutes les 5 minutes et les
détections toutes les 30 secondes. Le serveur ignore une perte si une autre sentinelle voit encore
l'appareil, pousse l'alerte par FCM (Android) ou APNs (iOS) et envoie un e-mail si aucune
confirmation n'arrive en 2 minutes. L'extension de notification iOS confirme même application fermée.

**Ligne.** `LineMonitorService` sonde la fonction `ping` (5 requêtes HEAD), puis une cible témoin en
cas d'échec total pour distinguer ligne coupée et cible en panne. Les épisodes sont recalculés sur
24 h ; les trous de mesure ne sont jamais comptés comme des coupures.

## Contraintes plateforme assumées

- iOS ne donne aucun RSSI Wi-Fi ni scan : l'interface l'explique et s'appuie sur les tests de connexion.
- iOS n'a pas de service de premier plan : une sentinelle iPhone doit rester ouverte, branchée, écran
  allumé ; l'écran affiche les conditions manquantes.
- WorkManager impose 15 minutes minimum ; BGTaskScheduler décide seul du moment d'exécution.

## Données personnelles

Adresses BLE, mesures brutes et observations d'appareils inconnus restent sur le téléphone, dans une
base SQLCipher dont la clé est protégée par le Keystore / la Keychain. Le serveur ne reçoit que des
noms choisis, des empreintes salées, des agrégats minute et les événements nécessaires aux alertes.
