#!/usr/bin/env bash
# NF-18 : une sauvegarde par jour (base et fichiers) dans le volume « backups », gardée 29 jours,
# puis copiée chiffrée hors du serveur si BACKUP_REMOTE (destination rclone) est défini.
set -uo pipefail
: "${PGHOST:?}" "${PGPASSWORD:?}" "${BACKUP_DIR:?}"
export PGUSER="${PGUSER:-postgres}" PGDATABASE="${PGDATABASE:-postgres}"
STORAGE_DIR="${STORAGE_DIR:-/storage}"
umask 077

# Seul le bucket de SignalTrack : le stockage est commun aux applications du serveur.
files() {
  local dirs
  dirs=$(cd "$STORAGE_DIR" 2>/dev/null && find . -type d -name signaltrack-exports -prune) || dirs=
  if [ -z "$dirs" ]; then
    echo "BACKUP WARNING: no signaltrack-exports under $STORAGE_DIR (no file yet, or wrong volume)" >&2
    return 0
  fi
  # xattrs : le type de contenu des fichiers y est rangé.
  printf '%s\n' "$dirs" | tar --xattrs -C "$STORAGE_DIR" -czf "$1.tmp" -T - && mv "$1.tmp" "$1"
}

offsite() {
  [ -n "${BACKUP_REMOTE:-}" ] || { echo "BACKUP WARNING: BACKUP_REMOTE not set, copies stay on this server" >&2; return 0; }
  [ -n "${BACKUP_PASSPHRASE:-}" ] || { echo "BACKUP_PASSPHRASE missing, nothing sent" >&2; return 1; }
  local f
  for f in "$@"; do
    [ -f "$f" ] || continue
    gpg --batch --yes --pinentry-mode loopback --passphrase-fd 3 --symmetric --cipher-algo AES256 \
      --output "$f.gpg" "$f" 3<<<"$BACKUP_PASSPHRASE" && rclone copy "$f.gpg" "$BACKUP_REMOTE" || { rm -f "$f.gpg"; return 1; }
    rm -f "$f.gpg"
  done
  rclone delete --min-age 29d "$BACKUP_REMOTE"
}

while true; do
  stamp=$(date +%Y%m%d-%H%M%S)
  db="$BACKUP_DIR/daily-$stamp.dump"
  storage="$BACKUP_DIR/daily-$stamp-storage.tar.gz"
  if pg_dump --format=custom --schema=signaltrack --schema=signaltrack_private --schema=auth --file="$db.tmp" \
    && mv "$db.tmp" "$db" && files "$storage" && offsite "$db" "$storage"; then
    echo "BACKUP OK $db"
    # Purge seulement après un succès : une panne prolongée ne détruit pas les dernières copies.
    find "$BACKUP_DIR" \( -name '*.dump' -o -name '*.tar.gz' \) -mtime +29 -delete
    sleep "${BACKUP_INTERVAL:-86400}"
  else
    echo "BACKUP FAILED" >&2
    rm -f "$db.tmp" "$storage.tmp"
    sleep "${BACKUP_RETRY:-3600}"
  fi
done
