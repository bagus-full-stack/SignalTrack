#!/usr/bin/env bash
# NF-18 : une sauvegarde par jour dans le volume « backups », gardée 29 jours.
# shortcut: copie sur le même serveur, sans les fichiers du Storage ; l'envoyer ailleurs pour survivre à la perte du disque.
set -uo pipefail
: "${PGHOST:?}" "${PGPASSWORD:?}" "${BACKUP_DIR:?}"
export PGUSER="${PGUSER:-postgres}" PGDATABASE="${PGDATABASE:-postgres}"
umask 077

while true; do
  file="$BACKUP_DIR/daily-$(date +%Y%m%d-%H%M%S).dump"
  if pg_dump --format=custom --schema=signaltrack --schema=signaltrack_private --schema=auth --file="$file.tmp" && mv "$file.tmp" "$file"; then
    echo "BACKUP OK $file"
    # Purge seulement après un succès : une panne prolongée ne détruit pas les dernières copies.
    find "$BACKUP_DIR" -name '*.dump' -mtime +29 -delete
    sleep "${BACKUP_INTERVAL:-86400}"
  else
    echo "BACKUP FAILED" >&2
    rm -f "$file.tmp"
    sleep "${BACKUP_RETRY:-3600}"
  fi
done
