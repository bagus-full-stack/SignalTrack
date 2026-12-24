-- Le serveur d'authentification est commun à plusieurs applications : à la suppression d'un compte,
-- l'utilisateur « auth » n'est supprimé que si aucune autre application n'a de données à son nom.
-- shortcut: détection par les colonnes uuid (et texte nommées user/owner/member/author) ; une application
-- qui stocke l'identifiant ailleurs n'est pas vue. Un projet Supabase dédié supprime ce besoin.
create or replace function signaltrack.used_by_other_apps(p_user uuid)
returns boolean language plpgsql security definer set search_path = '' set row_security = off as $$
declare
  c record;
  found boolean;
begin
  select exists(select 1 from storage.objects where bucket_id <> 'signaltrack-exports' and owner_id = p_user::text) into found;
  if found then return true; end if;
  for c in
    select n.nspname, t.relname, a.attname
    from pg_catalog.pg_attribute a
    join pg_catalog.pg_class t on t.oid = a.attrelid
    join pg_catalog.pg_namespace n on n.oid = t.relnamespace
    where t.relkind in ('r', 'p') and a.attnum > 0 and not a.attisdropped
      and n.nspname not like 'pg\_%'
      and n.nspname not in ('information_schema', 'auth', 'storage', 'realtime', '_realtime', 'vault', 'extensions',
        'net', 'cron', 'supabase_migrations', 'supabase_functions', '_analytics', '_supavisor', 'pgsodium',
        'pgsodium_masks', 'graphql', 'graphql_public', 'pgbouncer', 'tests', 'signaltrack', 'signaltrack_private')
      and (a.atttypid = 'uuid'::regtype
        or (a.atttypid in ('text'::regtype, 'varchar'::regtype) and a.attname ~* '(user|owner|member|author)'))
  loop
    execute format('select exists(select 1 from %I.%I where %I::text = $1)', c.nspname, c.relname, c.attname)
      into found using p_user::text;
    if found then return true; end if;
  end loop;
  return false;
exception when others then
  return true; -- dans le doute, l'identifiant est conservé
end $$;

revoke all on function signaltrack.used_by_other_apps(uuid) from public, anon, authenticated;
grant execute on function signaltrack.used_by_other_apps(uuid) to service_role;
