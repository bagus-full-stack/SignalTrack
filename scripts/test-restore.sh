#!/usr/bin/env bash
# S-13, NF-18 : une sauvegarde faite comme dans backup-loop.sh se restaure dans une base vide.
# Lancé après « supabase db start » ; DB_CONTAINER désigne le conteneur Postgres.
set -euo pipefail
c=${DB_CONTAINER:-$(docker ps --format '{{.Names}}' | grep -m1 '^supabase_db')}
run() { docker exec -e PGPASSWORD=postgres "$c" "$@"; }
sql() { run psql -U supabase_admin -h localhost -d "$1" -Atqc "$2"; }
count="select count(*) from pg_tables where schemaname in ('signaltrack','signaltrack_private','auth')"

run pg_dump -U supabase_admin -h localhost -d postgres --format=custom \
  --schema=signaltrack --schema=signaltrack_private --schema=auth --file=/tmp/restore.dump
sql postgres "drop database if exists restore_test"
sql postgres "create database restore_test template template0"
# Les extensions ne font pas partie d'une sauvegarde limitée à des schémas.
sql restore_test "create schema extensions; create extension if not exists pgcrypto with schema extensions; create extension if not exists \"uuid-ossp\" with schema extensions"
run pg_restore -U supabase_admin -h localhost -d restore_test --exit-on-error /tmp/restore.dump

expected=$(sql postgres "$count")
restored=$(sql restore_test "$count")
sql postgres "drop database restore_test"
[ "$expected" -gt 0 ] && [ "$expected" = "$restored" ] || { echo "RESTORE FAILED: $restored/$expected tables" >&2; exit 1; }
echo "RESTORE OK: $restored tables"
