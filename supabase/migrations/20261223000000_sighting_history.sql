-- Historique des détections d'un appareil (F-SEN-14) : device_sighting ne garde que la dernière.
create table public.sighting_history (
  id bigint generated always as identity primary key,
  tracked_device_id uuid not null references public.tracked_device (id) on delete cascade,
  sentinel_device_id uuid not null references public.app_device (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  seen_at timestamptz not null,
  proximity smallint
);
create index sighting_history_device_idx on public.sighting_history (tracked_device_id, seen_at desc);
alter table public.sighting_history enable row level security;
create policy sighting_history_select on public.sighting_history for select to authenticated using ((select auth.uid()) = user_id);
grant select on public.sighting_history to authenticated;

-- Une ligne par détection, au plus une toutes les 5 min par sentinelle ; 10 gardées par appareil.
create function private.record_sighting() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if exists (select 1 from public.sighting_history h
             where h.tracked_device_id = new.tracked_device_id and h.sentinel_device_id = new.sentinel_device_id
               and h.seen_at > new.seen_at - interval '5 minutes') then
    return new;
  end if;
  insert into public.sighting_history (tracked_device_id, sentinel_device_id, user_id, seen_at, proximity)
  values (new.tracked_device_id, new.sentinel_device_id, new.user_id, new.seen_at, new.proximity);
  delete from public.sighting_history h where h.tracked_device_id = new.tracked_device_id and h.id not in (
    select id from public.sighting_history where tracked_device_id = new.tracked_device_id order by seen_at desc limit 10);
  return new;
end $$;
create trigger sighting_history_record after insert or update on public.device_sighting
  for each row execute function private.record_sighting();

-- Purge alignée sur la rétention choisie par l'utilisateur.
create function private.purge_sighting_history() returns void
language sql security definer set search_path = '' as $$
  delete from public.sighting_history h where h.seen_at < now() - make_interval(days => coalesce(
    (select (s.data ->> 'retention_days')::int from public.user_setting s where s.user_id = h.user_id), 30));
$$;
do $$
begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('purge-sighting-history', '17 3 * * *', 'select private.purge_sighting_history()');
  end if;
end $$;
