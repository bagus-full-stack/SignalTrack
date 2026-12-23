#!/usr/bin/env bash
# Tourne dans le conteneur « deployer » (deploy/supabase). Usage : apply-supabase.sh <dossier avec migrations/ et functions/>
# Le serveur Supabase est partagé avec d'autres applications : au moindre doute, on s'arrête avant d'écrire.
set -euo pipefail

SRC="${1:?usage: apply-supabase.sh <dir>}"
: "${PGHOST:?}" "${PGPASSWORD:?set POSTGRES_PASSWORD in Coolify}" "${FUNCTIONS_DIR:?}" "${BACKUP_DIR:?}"
# « postgres », comme la CLI Supabase : les fonctions security definer n'appartiennent pas à un superutilisateur.
export PGUSER="${PGUSER:-postgres}" PGDATABASE="${PGDATABASE:-postgres}"
db() { psql -v ON_ERROR_STOP=1 -qtA "$@"; }

[ -d "$SRC/migrations" ] && [ -d "$FUNCTIONS_DIR" ] || { echo "ERROR: migrations or functions directory not found" >&2; exit 1; }

# 1. Le dossier des fonctions est commun : ne jamais écraser un dossier que SignalTrack n'a pas créé.
functions=()
for dir in "$SRC"/functions/*/; do
  name=$(basename "$dir")
  [ "$name" = "_tests" ] && continue
  if [ -e "$FUNCTIONS_DIR/$name" ] && [ ! -e "$FUNCTIONS_DIR/$name/.signaltrack" ]; then
    echo "ERROR: $FUNCTIONS_DIR/$name belongs to another application" >&2; exit 1
  fi
  functions+=("$name")
done

db -c "create schema if not exists signaltrack; create table if not exists signaltrack.migrations (
  filename text primary key, checksum text not null, applied_at timestamptz not null default now())"

# 2. Première installation : la base ne doit pas déjà contenir nos tables, ni un schéma « private » utilisé par
#    une autre application (la première migration y retire des droits sur tous les objets).
if [ "$(db -c 'select count(*) from signaltrack.migrations')" = 0 ]; then
  clash=$(db -c "select to_regclass('public.tracked_device') is not null
    or exists (select 1 from pg_class c join pg_namespace n on n.oid = c.relnamespace where n.nspname = 'private')
    or exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'private')")
  [ "$clash" = f ] || { echo "ERROR: tracked_device or schema private already exists, check by hand (docs/RELEASE.md)" >&2; exit 1; }
fi

# 3. Migrations en attente, chacune dans une transaction, après une sauvegarde.
backed_up=
for f in "$SRC"/migrations/*.sql; do
  name=$(basename "$f"); sum=$(tr -d '\r' < "$f" | sha256sum | cut -d' ' -f1)
  prev=$(db -c "select checksum from signaltrack.migrations where filename = '$name'")
  if [ -n "$prev" ]; then
    [ "$prev" = "$sum" ] || { echo "ERROR: $name changed after being applied" >&2; exit 1; }
    echo "skip   $name"; continue
  fi
  if [ -z "$backed_up" ]; then
    pg_dump --format=custom --schema=public --schema=private --schema=auth --file="$BACKUP_DIR/before-$(date +%Y%m%d-%H%M%S).dump"
    backed_up=1
  fi
  echo "apply  $name"
  { cat "$f"; echo; echo "insert into signaltrack.migrations (filename, checksum) values ('$name', '$sum');"; } | db -1
done
db -c "notify pgrst, 'reload schema'"

# 4. Fonctions.
for name in "${functions[@]}"; do
  mkdir -p "$FUNCTIONS_DIR/$name"
  touch "$FUNCTIONS_DIR/$name/.signaltrack"
  rsync -a --delete --exclude=.signaltrack "$SRC/functions/$name/" "$FUNCTIONS_DIR/$name/"
  echo "synced $name"
done
echo "functions read env (must be in the edge-functions compose 'environment'):"
grep -rhoE 'env\("[A-Z0-9_]+"\)' "$SRC/functions/_shared/env.ts" | cut -d'"' -f2 | grep -v '^SUPABASE_' | sort -u | sed 's/^/  - /'
