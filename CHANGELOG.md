# Journal des changements

Versions au format `MAJEUR.MINEUR.CORRECTIF`. Aucune version n'a encore été publiée.

## [Non publié]

### Ajouté
- Fonctions des versions 1.0, 1.1 et 1.2 du cahier des charges : scan et suivi BLE, alertes, Wi-Fi, historique et exports, compte et synchronisation facultatifs, sentinelle et notifications, partage de rapports, diagnostic et surveillance de la ligne, pièces, widgets, alerte d'appareil inconnu, batterie.
- Déploiement du backend par Coolify, sauvegarde quotidienne de la base et des fichiers, copie chiffrée hors serveur.
- Politique de confidentialité, conditions d'utilisation, licences open source.
- Traçabilité par identifiant d'exigence, liste de recette, inventaire des dépendances à chaque version.

### Corrigé
- Plantage pendant un scan avec le Bluetooth éteint ; avertissement sur l'écran d'ajout.
- Les appareils du mode démo ne restent plus dans la liste réelle.
- La synchronisation et les fonctions serveur ne perdent plus de données sur erreur.
- La suppression de compte préserve un identifiant utilisé par une autre application du serveur.
- Barre d'état lisible.
