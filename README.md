# SignalTrack

Application Android et iOS (Kotlin Multiplatform + Compose Multiplatform) pour suivre la proximité de
ses appareils Bluetooth, diagnostiquer son Wi-Fi et surveiller sa connexion internet. Backend :
Supabase auto-hébergé (Auth, Postgres avec RLS, Edge Functions, Storage).

Les fonctionnalités du cahier des charges (versions 1.0, 1.1 et 1.2) sont codées dans une seule
version. Elles ne sont pas toutes validées : l'application n'a été essayée sur aucun téléphone réel
(voir « Limites connues »). Périmètre : suivi et recherche « chaud / froid », alertes d'oubli et de seuil, journal,
comparaison de sessions, export CSV / JSON / PDF et lien de partage, comptes (e-mail, Google, Apple),
synchronisation, sentinelles avec push FCM / APNs et repli e-mail, sentinelles par pièce, dernière
détection, alerte d'appareil inconnu, batterie GATT, assistant Wi-Fi, surveillance planifiée de la
ligne, widgets Android et iOS, mode démo, FR / EN.

## Limites connues

- iOS : le Swift (`iosApp/`) est compilé par la CI pour le simulateur, jamais essayé sur iPhone. La
  cible est iOS 15 ; les fonds de widget iOS 17 et l'écran verrouillé iOS 16 sont conditionnels.
- Aucune notification n'a été reçue de bout en bout : les clés Firebase et Apple et le fournisseur
  d'e-mails ne sont pas configurés sur le serveur.
- Suppression de compte : l'identifiant de connexion est conservé si une autre application du serveur
  s'en sert ; les stores peuvent le refuser.
- Politique de confidentialité et conditions : non relues par un juriste.
- Révocation Google : le jeton est confié au serveur (Android à la suppression, navigateur à la
  connexion). Non testée avec de vrais comptes ; sans jeton, l'écran indique la révocation manuelle.
- Actions « Vu » / « C'est à moi » / « Ignorer » et raccourcis radar iOS : compilés, non essayés.
- Sections 6, 7 et 12 à 19 du cahier des charges : non auditées.

## Qualité de connexion (F-NET-03)

| Niveau | Latence médiane | Perte | RSSI (Android) |
| --- | --- | --- | --- |
| Bon (tous les critères) | ≤ 60 ms | ≤ 1 % | ≥ -65 dBm |
| Mauvais (un seul suffit) | > 200 ms | > 5 % | < -80 dBm |

Entre les deux : moyen. Les six seuils sont réglables dans Réglages, « Qualité de connexion ».

## Textes (F-UX-05)

Les textes français et anglais sont dans les catalogues `Strings.kt` des modules `core`, `shared` et `composeApp`.

## Structure

| Dossier | Contenu |
|---|---|
| `core/` | Logique métier pure Kotlin, sans dépendance : lissage, proximité, présence, alertes, pièces, ligne, Wi-Fi, empreintes, synchronisation, exports. |
| `shared/` | Données et services : base SQLDelight + SQLCipher, dépôts, moteur de synchronisation, moteur de suivi, sentinelle, ligne, appareil inconnu, assistant Wi-Fi, exports, client Supabase, scan Kable. |
| `composeApp/` | Interface Compose commune, application Android (service de premier plan, WorkManager, FCM, widget Glance) et framework iOS. |
| `iosApp/` | Application iOS (SwiftUI hôte, Keychain, Wi-Fi, BGTaskScheduler, Sign in with Apple, widget WidgetKit, extension de notification). Projet généré par XcodeGen. |
| `supabase/` | Migration SQL (schéma, RLS, RPC, purge, cron), tests pgTAP, Edge Functions Deno et leurs tests. |
| `.github/workflows/` | CI des pull requests, CI de `main`, nightly, release, sauvegarde, rappels. |
| `docs/` | Architecture, tests, publication, matrice de traçabilité. |

## Démarrer

Prérequis : JDK 17, Android Studio (Narwhal ou plus récent), Xcode 26 sur Mac pour iOS, Deno 2 et la CLI
Supabase pour le backend.

```bash
cp local.properties.example local.properties     # renseigner l'URL et la clé anon Supabase
./gradlew :composeApp:installDebug               # Android
cd iosApp && xcodegen generate && open SignalTrack.xcodeproj   # iOS
```

Sans URL Supabase, l'application fonctionne en mode local (sans compte) ; le mode démo permet de tout
essayer sans appareil Bluetooth.

### Backend

```bash
cp supabase/.env.example supabase/.env           # secrets des fonctions, jamais versionnés
supabase db reset                                # migrations en local (serveur : voir docs/RELEASE.md)
supabase test db                                 # tests pgTAP
cd supabase/functions && deno test --allow-env _tests/
```

En base, définir `app.notify_url` et `app.notify_secret` (voir la migration) pour l'envoi des alertes,
puis la politique de version dans `signaltrack.app_version_policy`.

Le serveur Supabase est partagé avec d'autres applications : SignalTrack utilise les schémas
`signaltrack` et `signaltrack_private`, à ajouter à `PGRST_DB_SCHEMAS`. Ses fonctions publiques (`web`,
`notify`, `ping`, `min-version`) doivent être exemptées de JWT dans la fonction `main` du serveur.

## Tests

```bash
./gradlew :core:jvmTest :shared:testDebugUnitTest koverVerify   # logique partagée (seuil 80 %)
./gradlew :shared:iosSimulatorArm64Test                          # mêmes tests sur simulateur iOS
./gradlew :composeApp:connectedDebugAndroidTest                  # parcours UI (émulateur)
```

Détails et résultats : [docs/TESTING.md](docs/TESTING.md).

## Publication

Une étiquette `vX.Y.Z` lance la release : AAB signé vers la piste interne Google Play, build TestFlight.
Le backend ne suit pas les étiquettes : Coolify redéploie migrations et fonctions **en production** depuis la
branche `prod`, que la CI de `main` avance quand tous les contrôles passent. Voir [docs/RELEASE.md](docs/RELEASE.md).
