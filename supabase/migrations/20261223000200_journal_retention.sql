-- F-JRN-01 : « sentinelle hors ligne » est détectée par le serveur, il l'inscrit donc au journal.
create function private.journal_sentinel_offline() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  insert into public.journal_event (id, user_id, type, occurred_at)
  values (new.id, new.user_id, 'sentinel_offline', new.occurred_at)
  on conflict (id) do nothing;
  return new;
end $$;

create trigger sentinel_offline_journal after insert on public.sentinel_event
for each row when (new.type = 'sentinel_offline') execute function private.journal_sentinel_offline();

-- F-JRN-05 : le journal distant suit la rétention choisie, comme les mesures (30 jours par défaut).
create function private.purge_journal() returns void
language sql security definer set search_path = '' as $$
  delete from public.journal_event j where j.occurred_at < now() - make_interval(days => coalesce(
    (select (s.data ->> 'retention_days')::int from public.user_setting s where s.user_id = j.user_id), 30));
$$;

do $$
begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('signaltrack-journal-purge', '19 3 * * *', 'select private.purge_journal()');
  end if;
end $$;
