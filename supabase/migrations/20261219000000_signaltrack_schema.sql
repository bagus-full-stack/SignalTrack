-- SignalTrack : schéma distant complet (version unique du produit).
-- Principes : aucune adresse d'appareil ni mesure brute côté serveur ; RLS sur toutes les tables
-- exposées ; modified_at (téléphone, borné) tranche les conflits, updated_at (serveur) sert de curseur.

create extension if not exists pgcrypto with schema extensions;

-- Schéma dédié : le serveur Supabase est commun à plusieurs applications.
create schema if not exists signaltrack;
grant usage on schema signaltrack to anon, authenticated, service_role;
-- Mêmes droits par défaut que « public » ; la RLS protège les lignes.
alter default privileges in schema signaltrack grant all on tables to anon, authenticated, service_role;
alter default privileges in schema signaltrack grant all on functions to anon, authenticated, service_role;
alter default privileges in schema signaltrack grant all on sequences to anon, authenticated, service_role;

create schema if not exists signaltrack_private;
revoke all on schema signaltrack_private from public;

-- ---------------------------------------------------------------------------------------------
-- Types
-- ---------------------------------------------------------------------------------------------
create type signaltrack.platform as enum ('android', 'ios');
create type signaltrack.device_role as enum ('sentinel', 'receiver');
create type signaltrack.alert_type as enum ('threshold', 'loss');
create type signaltrack.event_type as enum ('lost', 'recovered', 'threshold_crossed', 'sentinel_offline', 'low_battery', 'line_outage', 'line_restored');
create type signaltrack.notif_state as enum ('queued', 'sent', 'failed', 'confirmed', 'email_sent');
create type signaltrack.episode_kind as enum ('outage', 'degradation');

-- ---------------------------------------------------------------------------------------------
-- Fonctions utilitaires
-- ---------------------------------------------------------------------------------------------
create function signaltrack.set_updated_at() returns trigger
language plpgsql set search_path = '' as $$
begin
  new.updated_at := now();
  return new;
end $$;

-- Un horodatage de téléphone à plus de 5 minutes dans le futur est ramené à l'heure du serveur.
create function signaltrack.clamp_modified_at() returns trigger
language plpgsql set search_path = '' as $$
begin
  if new.modified_at is null or new.modified_at > now() + interval '5 minutes' then
    new.modified_at := now();
  end if;
  return new;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------
create table signaltrack.user_setting (
  user_id uuid primary key references auth.users (id) on delete cascade,
  data jsonb not null default '{}'::jsonb,
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- Téléphones du compte : sentinelles et récepteurs.
create table signaltrack.app_device (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  platform signaltrack.platform not null,
  role signaltrack.device_role not null default 'receiver',
  name text not null check (char_length(name) between 1 and 60),
  room text check (room is null or char_length(room) between 1 and 40),
  room_offset_db real not null default 0 check (room_offset_db between -30 and 30),
  last_heartbeat_at timestamptz,
  battery_percent smallint check (battery_percent between 0 and 100),
  charging boolean,
  app_version text check (app_version is null or char_length(app_version) <= 20),
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);
create index app_device_user_idx on signaltrack.app_device (user_id) where deleted_at is null;

create table signaltrack.device_token (
  app_device_id uuid primary key references signaltrack.app_device (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  platform signaltrack.platform not null,
  token text not null check (char_length(token) between 16 and 4096),
  updated_at timestamptz not null default now()
);

-- Appareils BLE suivis : UUID interne et empreinte salée, jamais l'adresse.
create table signaltrack.tracked_device (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  display_name text not null check (char_length(display_name) between 1 and 60),
  fingerprint_hash text check (fingerprint_hash is null or fingerprint_hash ~ '^[0-9a-f]{64}$'),
  rssi_at_one_meter smallint check (rssi_at_one_meter between -100 and -20),
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);
create index tracked_device_user_idx on signaltrack.tracked_device (user_id, updated_at, id);
create index tracked_device_fingerprint_idx on signaltrack.tracked_device (user_id, fingerprint_hash);

create table signaltrack.alert_rule (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  tracked_device_id uuid not null references signaltrack.tracked_device (id) on delete cascade,
  type signaltrack.alert_type not null,
  threshold_dbm smallint check (threshold_dbm between -110 and -20),
  loss_delay_s integer check (loss_delay_s between 10 and 600),
  enabled boolean not null default true,
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  check ((type = 'threshold' and threshold_dbm is not null) or (type = 'loss' and loss_delay_s is not null))
);
create index alert_rule_user_idx on signaltrack.alert_rule (user_id, updated_at, id);

-- Une valeur agrégée par minute et par appareil suivi.
create table signaltrack.measurement_minute (
  tracked_device_id uuid not null references signaltrack.tracked_device (id) on delete cascade,
  minute timestamptz not null check (date_trunc('minute', minute) = minute),
  user_id uuid not null references auth.users (id) on delete cascade,
  rssi_avg real not null check (rssi_avg between -127 and 20),
  rssi_min smallint not null,
  rssi_max smallint not null,
  samples integer not null check (samples > 0),
  updated_at timestamptz not null default now(),
  primary key (tracked_device_id, minute),
  check (rssi_min <= rssi_max)
);
create index measurement_minute_user_idx on signaltrack.measurement_minute (user_id, minute desc);

-- Dernière détection de chaque appareil par chaque sentinelle (aucune position GPS).
create table signaltrack.device_sighting (
  tracked_device_id uuid not null references signaltrack.tracked_device (id) on delete cascade,
  sentinel_device_id uuid not null references signaltrack.app_device (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  seen_at timestamptz not null,
  rssi_smoothed real check (rssi_smoothed between -127 and 20),
  proximity smallint check (proximity between 0 and 3),
  updated_at timestamptz not null default now(),
  primary key (tracked_device_id, sentinel_device_id)
);
create index device_sighting_user_idx on signaltrack.device_sighting (user_id, seen_at desc);

-- Dernière détection, toutes sentinelles confondues (F-SEN-13).
create view signaltrack.last_seen with (security_invoker = true) as
select distinct on (s.tracked_device_id)
  s.tracked_device_id, s.user_id, s.sentinel_device_id, d.name as sentinel_name, d.room,
  s.seen_at, s.proximity, s.rssi_smoothed
from signaltrack.device_sighting s
join signaltrack.app_device d on d.id = s.sentinel_device_id
order by s.tracked_device_id, s.seen_at desc;

-- Événements de sentinelle ; la clé d'idempotence évite les doublons.
create table signaltrack.sentinel_event (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users (id) on delete cascade,
  sentinel_device_id uuid references signaltrack.app_device (id) on delete set null,
  tracked_device_id uuid references signaltrack.tracked_device (id) on delete cascade,
  type signaltrack.event_type not null,
  occurred_at timestamptz not null,
  idempotency_key text not null check (char_length(idempotency_key) between 8 and 200),
  created_at timestamptz not null default now(),
  unique (user_id, idempotency_key)
);
create index sentinel_event_user_idx on signaltrack.sentinel_event (user_id, occurred_at desc);

create table signaltrack.notification_status (
  id uuid primary key default gen_random_uuid(),
  event_id uuid not null references signaltrack.sentinel_event (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  target_device_id uuid not null references signaltrack.app_device (id) on delete cascade,
  state signaltrack.notif_state not null default 'queued',
  error text,
  updated_at timestamptz not null default now(),
  unique (event_id, target_device_id)
);

-- Journal d'événements de l'appareil, synchronisé quand la synchronisation est active (F-JRN-01).
create table signaltrack.journal_event (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  tracked_device_id uuid references signaltrack.tracked_device (id) on delete cascade,
  type text not null check (type in ('lost', 'recovered', 'threshold_crossed', 'sentinel_offline', 'wifi_changed', 'low_battery', 'line_outage', 'line_restored', 'unknown_device')),
  occurred_at timestamptz not null,
  detail jsonb not null default '{}'::jsonb check (pg_column_size(detail) <= 2048),
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);
create index journal_event_user_idx on signaltrack.journal_event (user_id, updated_at, id);

create table signaltrack.session_note (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  tracked_device_id uuid not null references signaltrack.tracked_device (id) on delete cascade,
  started_at timestamptz not null,
  ended_at timestamptz,
  note text not null check (char_length(note) between 1 and 500),
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  check (ended_at is null or ended_at >= started_at)
);

create table signaltrack.share_link (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users (id) on delete cascade,
  storage_path text not null check (storage_path ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(pdf|csv|json)$'),
  expires_at timestamptz not null,
  revoked_at timestamptz,
  created_at timestamptz not null default now(),
  check (expires_at > created_at and expires_at <= created_at + interval '30 days 1 minute')
);
create index share_link_user_idx on signaltrack.share_link (user_id) where revoked_at is null;

create table signaltrack.line_probe (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  app_device_id uuid not null references signaltrack.app_device (id) on delete cascade,
  probed_at timestamptz not null,
  median_ms real check (median_ms >= 0),
  loss_pct real not null check (loss_pct between 0 and 100),
  jitter_ms real check (jitter_ms >= 0),
  network_type text not null check (network_type in ('wifi', 'cellular', 'other')),
  rssi_dbm smallint check (rssi_dbm between -127 and 20), -- Android seulement
  control_reachable boolean,
  updated_at timestamptz not null default now()
);
create index line_probe_user_idx on signaltrack.line_probe (user_id, probed_at desc);

create table signaltrack.line_episode (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  app_device_id uuid not null references signaltrack.app_device (id) on delete cascade,
  kind signaltrack.episode_kind not null,
  cause text check (cause in ('line_down', 'target_down', 'unknown')),
  started_at timestamptz not null,
  ended_at timestamptz,
  modified_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (ended_at is null or ended_at >= started_at)
);

create table signaltrack.feature_flag (
  key text primary key check (key ~ '^[a-z0-9_]{2,60}$'),
  platform signaltrack.platform,
  percentage smallint not null default 0 check (percentage between 0 and 100)
);

create table signaltrack.app_version_policy (
  platform signaltrack.platform primary key,
  min_supported text not null check (min_supported ~ '^\d+\.\d+\.\d+$'),
  latest text not null check (latest ~ '^\d+\.\d+\.\d+$')
);
insert into signaltrack.app_version_policy values ('android', '1.0.0', '1.0.0'), ('ios', '1.0.0', '1.0.0');

-- Données réservées aux fonctions serveur (schéma non exposé par l'API).
create table signaltrack_private.provider_token (
  user_id uuid not null references auth.users (id) on delete cascade,
  provider text not null check (provider in ('apple', 'google')),
  refresh_token text not null,
  updated_at timestamptz not null default now(),
  primary key (user_id, provider)
);

create table signaltrack_private.rate_limit (
  key text not null,
  window_start timestamptz not null,
  hits integer not null default 0,
  primary key (key, window_start)
);

create table signaltrack_private.deletion_request (
  id uuid primary key default gen_random_uuid(),
  email text not null,
  token_hash text not null,
  expires_at timestamptz not null,
  confirmed_at timestamptz,
  created_at timestamptz not null default now()
);

-- ---------------------------------------------------------------------------------------------
-- Déclencheurs
-- ---------------------------------------------------------------------------------------------
do $$
declare t text;
begin
  foreach t in array array['user_setting', 'app_device', 'device_token', 'tracked_device', 'alert_rule',
                           'measurement_minute', 'device_sighting', 'notification_status', 'journal_event',
                           'session_note', 'line_probe', 'line_episode']
  loop
    execute format('create trigger %I before insert or update on signaltrack.%I
                    for each row execute function signaltrack.set_updated_at()', t || '_set_updated_at', t);
  end loop;
  foreach t in array array['user_setting', 'app_device', 'tracked_device', 'alert_rule', 'journal_event',
                           'session_note', 'line_episode']
  loop
    execute format('create trigger %I before insert or update on signaltrack.%I
                    for each row execute function signaltrack.clamp_modified_at()', t || '_clamp_modified_at', t);
  end loop;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Synchronisation : la dernière modification gagne (annexes, partie A.2)
-- ---------------------------------------------------------------------------------------------
create function signaltrack.sync_push(p_table text, p_rows jsonb) returns integer
language plpgsql security invoker set search_path = '' as $$
declare
  conflict_col text;
  cols text;
  sets text;
  affected integer := 0;
  n integer;
  r jsonb;
  uid uuid := auth.uid();
begin
  if uid is null then raise exception 'authentication required' using errcode = '28000'; end if;
  if p_table not in ('user_setting', 'app_device', 'tracked_device', 'alert_rule', 'journal_event', 'session_note', 'line_episode') then
    raise exception 'table % is not synchronisable', p_table using errcode = '22023';
  end if;
  if jsonb_typeof(p_rows) <> 'array' or jsonb_array_length(p_rows) > 500 then
    raise exception 'p_rows must be an array of at most 500 rows' using errcode = '22023';
  end if;
  conflict_col := case when p_table = 'user_setting' then 'user_id' else 'id' end;
  for r in select value from jsonb_array_elements(p_rows) loop
    r := r || jsonb_build_object('user_id', uid);
    -- Seules les colonnes présentes dans la ligne sont écrites : les autres gardent leur valeur par défaut.
    select string_agg(format('%I', column_name), ', ' order by ordinal_position),
           string_agg(format('%1$I = excluded.%1$I', column_name), ', ' order by ordinal_position)
             filter (where column_name not in ('id', 'user_id'))
      into cols, sets
      from information_schema.columns
     where table_schema = 'signaltrack' and table_name = p_table
       and column_name <> 'updated_at' and r ? column_name;
    if sets is null then continue; end if;
    execute format(
      'insert into signaltrack.%1$I (%2$s) select %2$s from jsonb_populate_record(null::signaltrack.%1$I, $1)
       on conflict (%3$I) do update set %4$s where signaltrack.%1$I.modified_at < excluded.modified_at',
      p_table, cols, conflict_col, sets) using r;
    get diagnostics n = row_count;
    affected := affected + n;
  end loop;
  return affected;
end $$;

-- Reprise par pages, curseur (updated_at, id) pour ne perdre aucune ligne de même horodatage.
create function signaltrack.sync_pull(p_table text, p_after_ts timestamptz, p_after_id text, p_limit integer default 500)
returns setof jsonb
language plpgsql stable security invoker set search_path = '' as $$
declare key_col text;
begin
  if auth.uid() is null then raise exception 'authentication required' using errcode = '28000'; end if;
  if p_table not in ('user_setting', 'app_device', 'tracked_device', 'alert_rule', 'journal_event', 'session_note',
                     'line_episode', 'measurement_minute', 'device_sighting', 'line_probe') then
    raise exception 'table % is not readable by sync', p_table using errcode = '22023';
  end if;
  key_col := case p_table
    when 'user_setting' then 'user_id'
    when 'measurement_minute' then 'tracked_device_id::text || minute::text'
    when 'device_sighting' then 'tracked_device_id::text || sentinel_device_id::text'
    else 'id' end;
  return query execute format(
    'select to_jsonb(t) || jsonb_build_object(''_cursor_id'', (%2$s)::text) from signaltrack.%1$I t
      where (t.updated_at, (%2$s)::text) > ($1, coalesce($2, ''''))
      order by t.updated_at, (%2$s)::text limit $3',
    p_table, key_col)
  using coalesce(p_after_ts, '-infinity'::timestamptz), p_after_id, least(greatest(p_limit, 1), 500);
end $$;

-- ---------------------------------------------------------------------------------------------
-- Limitation de débit et tâches planifiées (exécutées par les fonctions serveur ou pg_cron)
-- ---------------------------------------------------------------------------------------------
create function signaltrack_private.hit_rate_limit(p_key text, p_limit integer, p_window_seconds integer) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
  w timestamptz := to_timestamp(floor(extract(epoch from now()) / p_window_seconds) * p_window_seconds);
  h integer;
begin
  insert into signaltrack_private.rate_limit (key, window_start, hits) values (p_key, w, 1)
  on conflict (key, window_start) do update set hits = signaltrack_private.rate_limit.hits + 1
  returning hits into h;
  return h <= p_limit;
end $$;

-- Perte agrégée entre sentinelles (F-ROM-05) : vrai si une autre sentinelle a vu l'appareil récemment.
create function signaltrack.seen_by_other_sentinel(p_device uuid, p_sentinel uuid, p_within_seconds integer)
returns boolean
language sql stable security invoker set search_path = '' as $$
  select exists (
    select 1 from signaltrack.device_sighting
     where tracked_device_id = p_device and sentinel_device_id <> p_sentinel
       and seen_at > now() - make_interval(secs => p_within_seconds));
$$;

create function signaltrack_private.purge_expired() returns void
language plpgsql security definer set search_path = '' as $$
begin
  delete from signaltrack.tracked_device where deleted_at < now() - interval '30 days';
  delete from signaltrack.alert_rule where deleted_at < now() - interval '30 days';
  delete from signaltrack.session_note where deleted_at < now() - interval '30 days';
  delete from signaltrack.journal_event where deleted_at < now() - interval '30 days' or occurred_at < now() - interval '400 days';
  delete from signaltrack.app_device where deleted_at < now() - interval '30 days';
  delete from signaltrack.sentinel_event where occurred_at < now() - interval '30 days';
  delete from signaltrack.share_link where expires_at < now() - interval '7 days';
  delete from signaltrack_private.rate_limit where window_start < now() - interval '1 day';
  delete from signaltrack_private.deletion_request where expires_at < now() - interval '1 day';
  -- Rétention choisie par l'utilisateur (30 jours par défaut).
  delete from signaltrack.measurement_minute m
   where m.minute < now() - make_interval(days => coalesce(
     (select (s.data ->> 'retention_days')::int from signaltrack.user_setting s where s.user_id = m.user_id), 30));
  delete from signaltrack.line_probe p
   where p.probed_at < now() - make_interval(days => coalesce(
     (select (s.data ->> 'retention_days')::int from signaltrack.user_setting s where s.user_id = p.user_id), 30));
end $$;

-- Sentinelle silencieuse depuis 15 minutes : un seul événement par silence.
create function signaltrack_private.detect_silent_sentinels() returns integer
language plpgsql security definer set search_path = '' as $$
declare n integer;
begin
  insert into signaltrack.sentinel_event (user_id, sentinel_device_id, type, occurred_at, idempotency_key)
  select d.user_id, d.id, 'sentinel_offline', now(), 'offline:' || d.id || ':' || extract(epoch from d.last_heartbeat_at)::bigint
    from signaltrack.app_device d
   where d.role = 'sentinel' and d.deleted_at is null
     and d.last_heartbeat_at < now() - interval '15 minutes'
  on conflict (user_id, idempotency_key) do nothing;
  get diagnostics n = row_count;
  return n;
end $$;

-- Planification, si pg_cron est installé (à vérifier sur l'instance, phase 0).
do $$
begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('signaltrack-purge', '15 3 * * *', 'select signaltrack_private.purge_expired()');
    perform cron.schedule('signaltrack-silent-sentinels', '* * * * *', 'select signaltrack_private.detect_silent_sentinels()');
  end if;
end $$;

-- Envoi des notifications : chaque événement appelle la fonction notify, si pg_net est installé.
create function signaltrack_private.dispatch_event() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  url text := current_setting('app.notify_url', true);
  secret text := current_setting('app.notify_secret', true);
begin
  if url is not null and exists (select 1 from pg_extension where extname = 'pg_net') then
    perform net.http_post(
      url := url,
      body := jsonb_build_object('event_id', new.id),
      headers := jsonb_build_object('Content-Type', 'application/json', 'X-Notify-Secret', coalesce(secret, '')));
  end if;
  return new;
end $$;

create trigger sentinel_event_dispatch after insert on signaltrack.sentinel_event
for each row execute function signaltrack_private.dispatch_event();

-- Repli par e-mail après 2 minutes sans confirmation (F-SEN-11) : balayage chaque minute.
create function signaltrack_private.sweep_fallbacks() returns void
language plpgsql security definer set search_path = '' as $$
declare
  url text := current_setting('app.notify_url', true);
  secret text := current_setting('app.notify_secret', true);
begin
  if url is not null and exists (select 1 from pg_extension where extname = 'pg_net') then
    perform net.http_post(
      url := url,
      body := '{"sweep": true}'::jsonb,
      headers := jsonb_build_object('Content-Type', 'application/json', 'X-Notify-Secret', coalesce(secret, '')));
  end if;
end $$;

do $$
begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('signaltrack-fallback-sweep', '* * * * *', 'select signaltrack_private.sweep_fallbacks()');
  end if;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Sécurité au niveau des lignes
-- ---------------------------------------------------------------------------------------------
do $$
declare t text;
begin
  foreach t in array array['user_setting', 'app_device', 'tracked_device', 'alert_rule', 'measurement_minute',
                           'device_sighting', 'journal_event', 'session_note', 'line_probe', 'line_episode', 'device_token']
  loop
    execute format('alter table signaltrack.%I enable row level security', t);
    execute format('create policy %I on signaltrack.%I for select to authenticated using ((select auth.uid()) = user_id)', t || '_select', t);
    execute format('create policy %I on signaltrack.%I for insert to authenticated with check ((select auth.uid()) = user_id)', t || '_insert', t);
    execute format('create policy %I on signaltrack.%I for update to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id)', t || '_update', t);
    execute format('create policy %I on signaltrack.%I for delete to authenticated using ((select auth.uid()) = user_id)', t || '_delete', t);
  end loop;
end $$;

-- Les références vers d'autres lignes doivent appartenir au même utilisateur.
create function signaltrack.assert_same_owner() returns trigger
language plpgsql security definer set search_path = '' as $$
declare owner uuid;
begin
  -- Champs testés dans des blocs séparés : NEW n'a pas les mêmes colonnes selon la table.
  if tg_table_name in ('alert_rule', 'measurement_minute', 'device_sighting', 'session_note', 'journal_event', 'sentinel_event') then
    if new.tracked_device_id is not null then
      select user_id into owner from signaltrack.tracked_device where id = new.tracked_device_id;
      if owner is distinct from new.user_id then raise exception 'tracked device belongs to another user' using errcode = '42501'; end if;
    end if;
  end if;
  if tg_table_name = 'device_sighting' then
    select user_id into owner from signaltrack.app_device where id = new.sentinel_device_id;
    if owner is distinct from new.user_id then raise exception 'sentinel belongs to another user' using errcode = '42501'; end if;
  end if;
  if tg_table_name in ('line_probe', 'line_episode', 'device_token') then
    select user_id into owner from signaltrack.app_device where id = new.app_device_id;
    if owner is distinct from new.user_id then raise exception 'device belongs to another user' using errcode = '42501'; end if;
  end if;
  return new;
end $$;

do $$
declare t text;
begin
  foreach t in array array['alert_rule', 'measurement_minute', 'device_sighting', 'session_note', 'journal_event',
                           'sentinel_event', 'line_probe', 'line_episode', 'device_token']
  loop
    execute format('create trigger %I before insert or update on signaltrack.%I
                    for each row execute function signaltrack.assert_same_owner()', t || '_same_owner', t);
  end loop;
end $$;

-- Lecture seule côté client ; écritures par les fonctions serveur (clé de service).
alter table signaltrack.sentinel_event enable row level security;
create policy sentinel_event_select on signaltrack.sentinel_event for select to authenticated using ((select auth.uid()) = user_id);

alter table signaltrack.notification_status enable row level security;
create policy notification_status_select on signaltrack.notification_status for select to authenticated using ((select auth.uid()) = user_id);

alter table signaltrack.share_link enable row level security;
create policy share_link_select on signaltrack.share_link for select to authenticated using ((select auth.uid()) = user_id);

alter table signaltrack.feature_flag enable row level security;
create policy feature_flag_select on signaltrack.feature_flag for select to authenticated, anon using (true);

alter table signaltrack.app_version_policy enable row level security;
create policy app_version_policy_select on signaltrack.app_version_policy for select to authenticated, anon using (true);

revoke all on all tables in schema signaltrack_private from public, anon, authenticated;
revoke all on all functions in schema signaltrack_private from public, anon, authenticated;
grant usage on schema signaltrack_private to service_role;
grant all on all tables in schema signaltrack_private to service_role;
grant execute on all functions in schema signaltrack_private to service_role;

grant execute on function signaltrack.sync_push(text, jsonb) to authenticated;
grant execute on function signaltrack.sync_pull(text, timestamptz, text, integer) to authenticated;
grant execute on function signaltrack.seen_by_other_sentinel(uuid, uuid, integer) to authenticated, service_role;
revoke execute on function signaltrack.sync_push(text, jsonb) from anon;
revoke execute on function signaltrack.sync_pull(text, timestamptz, text, integer) from anon;

-- ---------------------------------------------------------------------------------------------
-- Stockage des rapports : bucket privé, un dossier par utilisateur
-- ---------------------------------------------------------------------------------------------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('signaltrack-exports', 'signaltrack-exports', false, 10485760, array['application/pdf', 'text/csv', 'application/json'])
on conflict (id) do nothing;

create policy signaltrack_exports_select on storage.objects for select to authenticated
  using (bucket_id = 'signaltrack-exports' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy signaltrack_exports_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'signaltrack-exports' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy signaltrack_exports_delete on storage.objects for delete to authenticated
  using (bucket_id = 'signaltrack-exports' and (storage.foldername(name))[1] = (select auth.uid())::text);
