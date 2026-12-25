# Publication

## Secrets et variables GitHub (environnements `staging` et `production`)

| Nom | Type | Usage |
|---|---|---|
| `SUPABASE_URL`, `SUPABASE_STAGING_URL` | variable | URL publique de Supabase |
| `SUPABASE_ANON_KEY`, `SUPABASE_STAGING_ANON_KEY` | secret | clé anon (protégée par RLS) |
| `GOOGLE_WEB_CLIENT_ID` | variable | client OAuth « Web » (audience du jeton Google natif) |
| `WEB_BASE_URL`, `WEB_BASE_URL_STAGING` | variable | pages confidentialité / suppression de compte |
| `DATABASE_URL` | secret (environnement `backup`) | connexion Postgres de la sauvegarde quotidienne |
| `BACKUP_PASSPHRASE` | secret (environnement `backup`, avec `DATABASE_URL`, sans approbation) | chiffrement de la sauvegarde quotidienne |
| `ANDROID_KEYSTORE_B64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` | secrets | signature Android |
| `GOOGLE_SERVICES_JSON` | secret | configuration Firebase (FCM uniquement) |
| `PLAY_JSON_KEY` | secret | compte de service Google Play |
| `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8` | secrets | clé API App Store Connect |
| `MATCH_GIT_URL`, `MATCH_PASSWORD` | secrets | certificats iOS (fastlane match) |
| `APPLE_TEAM_ID` | variable | équipe Apple |

L'environnement `production` exige une approbation manuelle.

## Déploiement du backend (Coolify)

Le Supabase auto-hébergé est **partagé avec d'autres applications**. L'application Coolify
`signaltrack-supabase-deployer` (`deploy/supabase/`, variable `POSTGRES_PASSWORD`) lance
`scripts/apply-supabase.sh` à chaque redéploiement : sauvegarde, migrations en attente, Edge Functions.
Il n'y a qu'un serveur, et le déploiement automatique est actif. Coolify doit suivre la branche **`prod`** (réglage de
l'application, « Git Branch ») : la CI de `main` ne l'avance que si tous les contrôles passent. Tant que Coolify suit `main`,
un push sur `main` part en production sans contrôle.

À vérifier avant le premier déploiement :

- **Schéma dédié** `signaltrack` : ajouter `signaltrack,signaltrack_private` à `PGRST_DB_SCHEMAS` du service Supabase
  puis le redémarrer, sinon l'API répond « schema must be one of the following ».
  **Seulement après un `DEPLOY OK`** : un schéma absent dans cette liste coupe l'API REST de toutes les
  applications (erreur 503).
- **Comptes communs** : « supprimer mon compte » efface les données SignalTrack puis supprime l'utilisateur `auth`,
  sauf si une autre application du serveur a des données à son nom (`signaltrack.used_by_other_apps`) ; dans ce
  cas seules les sessions sont fermées. Les stores peuvent contester ce cas : un Supabase dédié l'évite.
- Le service `edge-functions` doit recevoir les variables listées à la fin du journal du déployeur, et ne pas
  exiger de JWT pour `ping`, `min-version`, `notify` et `web`.
- `app.notify_url` et `app.notify_secret` sont à définir en base.
- Si le script s'arrête sur « already exists », des objets du même nom existent : ne rien forcer, comparer à la main.
  Des migrations SignalTrack déjà appliquées s'enregistrent dans `signaltrack_private.migrations` (`filename`,
  `checksum` = SHA-256 du fichier en fins de ligne LF).

## Staging et distribution interne (§ 12.1)

- **Backend de staging** : une seconde application Coolify, sur un Supabase distinct et sans données réelles, qui suit `main`.
  La production suit `prod` : chaque fusion passe donc d'abord par le staging.
- **Distribution après fusion** : poser la variable de dépôt `DISTRIBUTE_INTERNAL=true` une fois les secrets de l'environnement
  `staging` remplis. `ci-main` envoie alors l'AAB signé sur la piste interne Google Play et le build sur TestFlight.
- **CodeQL** : variable de dépôt `CODEQL=true` si GitHub Advanced Security est activé (dépôt privé).
- **Inventaire et vulnérabilités** : activer « Dependency graph » dans les réglages du dépôt ; la release joint `sbom.spdx.json`.
- **Contrôles de nuit** : tests d'interface Android et iOS, démarrage à froid, OSV, CodeQL, restauration d'une sauvegarde
  dans une base d'essai (`scripts/test-restore.sh`).

## Étapes

0. Déplacer « Non publié » de `CHANGELOG.md` sous le numéro de la version.

1. Mettre à jour `app_version_policy.latest` si besoin ; `min_supported` seulement pour bloquer une version.
2. `git tag v1.0.0 && git push origin v1.0.0`.
3. La release publie sur la piste interne Google Play et sur TestFlight, puis migre le backend.
4. Tester sur appareils réels (liste de contrôle ci-dessous), puis promouvoir :
   `bundle exec fastlane android promote rollout:0.1` puis `0.5`, puis `1.0` après 48 h sans anomalie.
5. Retour arrière backend : redéployer le commit précédent dans Coolify (fonctions). Une migration fautive se
   corrige par une nouvelle migration, ou en restaurant le fichier `before-*.dump` du volume `backups`.

## Contrôle sur appareils réels (avant promotion)

Liste par exigence : [RECETTE.md](RECETTE.md).

- Scan, suivi, mode chaud / froid, calibration à 1 m, lecture batterie (Android et iPhone).
- Perte d'un appareil écran éteint (Android, service actif) et notification.
- Sentinelle Android → alerte sur iPhone (APNs) et inversement (FCM) ; e-mail de repli en coupant le réseau du récepteur.
- Wi-Fi : SSID iOS avec la permission de localisation ; canaux Android.
- Surveillance de ligne pendant une nuit ; rapport sans fausse coupure.
- Connexion Google (Android natif, iOS navigateur) et Apple (iOS natif) ; suppression de compte.
- Widgets Android et iOS.

## Sauvegardes et reprise (NF-18)

Le service `backup` de `deploy/supabase/` écrit chaque jour dans le volume `backups` (29 jours) la base
(`daily-*.dump`) et les fichiers du Storage (`daily-*-storage.tar.gz`). Vérifier `BACKUP OK` et l'absence de
`BACKUP WARNING` dans ses Runtime Logs.

Copie hors serveur : définir dans Coolify `BACKUP_REMOTE` (`offsite:<bucket>/signaltrack`), `BACKUP_PASSPHRASE`,
`BACKUP_S3_ENDPOINT`, `BACKUP_S3_ACCESS_KEY_ID`, `BACKUP_S3_SECRET_ACCESS_KEY`. Les archives partent chiffrées ;
garder la phrase secrète ailleurs que sur le serveur. Restauration :
`gpg --decrypt <fichier>.gpg > <fichier>`, puis `pg_restore` (ci-dessous) et
`tar --xattrs -xzf <archive> -C <volume storage>`

`backup.yml` sauvegarde chaque nuit les schémas `signaltrack`, `signaltrack_private` et `auth`, essaie de le restaurer dans une base jetable,
puis garde l'archive chiffrée 30 jours. Restauration (objectif : moins de 4 h) :

1. Télécharger l'artefact `daily-backup-*` puis `gpg --decrypt backup.dump.gpg > backup.dump`.
2. Sur le serveur remis en place : `supabase db push`, puis, avec une connexion `supabase_admin` (`$ADMIN_URL`) :
   `psql "$ADMIN_URL" -c "truncate signaltrack.app_version_policy"`, puis
   `PGOPTIONS="-c session_replication_role=replica" pg_restore --data-only --no-owner --dbname="$ADMIN_URL" backup.dump`.
   Sans ce réglage, les déclencheurs renverraient les anciennes alertes. Des doublons sur les tables
   `schema_migrations` sont sans conséquence.
3. Vérifier la connexion d'un compte et la synchronisation.

Limite : les fichiers du Storage ne sont pas dans l'archive de `backup.yml` (ils sont dans celle du service `backup`).
Procédure essayée sur une base Supabase locale, jamais sur le serveur réel.
