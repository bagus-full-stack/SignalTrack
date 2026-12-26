# Tests

## Suites

| Suite | Commande | Contenu |
|---|---|---|
| Logique pure (`core`) | `./gradlew :core:jvmTest` | lissage, proximité, présence, alertes, statistiques, pièces, ligne, Wi-Fi, empreintes, détection d'appareil inconnu, synchronisation, exports, démo |
| Données et services (`shared`) | `./gradlew :shared:testDebugUnitTest` et `:shared:iosSimulatorArm64Test` | ISO 8601, codecs, dépôt et file d'envoi, convergence de deux téléphones via un serveur simulé, horloge en avance, erreurs réseau, pagination, moteur de suivi, sentinelle, ligne, appareil inconnu, pièces, assistant Wi-Fi, push, exports |
| Base de données | `supabase test db` | isolation RLS entre comptes, `sync_push` / `sync_pull`, fonctions serveur (purge, sentinelles silencieuses, dédoublonnage) |
| Edge Functions | `deno test --allow-env _tests/` | validation des entrées, idempotence, repli e-mail, liens de partage, suppression de compte, JWT APNs / FCM |
| Interface | `./gradlew :composeApp:connectedDebugAndroidTest` | parcours accueil → mode démo → ajout d'appareil (nightly, émulateur API 36) |
| Interface iOS | `xcodebuild … test` | même parcours (nightly, simulateur) |
| Traçabilité | `python3 scripts/check-traceability.py` | chaque exigence Must a un test ou une case de [RECETTE.md](RECETTE.md) (CI) |
| Restauration | `bash scripts/test-restore.sh` | sauvegarde restaurée dans une base d'essai (nightly) |

## Résultats de la dernière exécution (23/12/2026)

Exécutés dans l'environnement de développement de cette livraison :

| Suite | Résultat |
|---|---|
| `core` (51 tests) | 51 réussis |
| `shared`, logique commune (31 tests) | 31 réussis |
| SQL : 001 RLS (16 assertions), 002 sync (11), 003 fonctions (9) | toutes réussies |
| Deno (22 tests) + `deno check` des 11 fonctions | 22 réussis, vérification des types sans erreur |

Les modules applicatifs (`composeApp`, parties Android / iOS de `shared`, client Supabase, SQLDelight)
n'ont pas pu être compilés dans cet environnement : les dépôts Maven Central, Google Maven et Gradle
étaient bloqués par le réseau. Leur syntaxe a été vérifiée avec le compilateur Kotlin ; la compilation
complète, le lint Android, les tests sur simulateur iOS et le parcours UI tournent dans la CI
(`ci-pr.yml`) dès le premier push. Le Bluetooth réel et les notifications push se vérifient sur
appareils (liste de contrôle dans [RELEASE.md](RELEASE.md)).

## Ce qui est volontairement testé

- **Vie privée** : l'adresse BLE n'apparaît jamais dans les données envoyées ; les empreintes
  d'appareil inconnu ne reposent pas sur le fabricant (sinon tous les iPhone déclencheraient une alerte).
- **Synchronisation** : modifications concurrentes, horloge en avance d'un jour, suppression
  propagée, ligne refusée qui ne bloque pas la file, curseur avec plus de 1 200 lignes au même instant.
- **Alertes** : notification seulement avec une règle active, journal toujours alimenté, heures calmes.
- **Ligne** : une coupure puis un rétablissement donnent exactement deux notifications ; la cible
  témoin distingue la panne de ligne.
