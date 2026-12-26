-- La ligne d'un lien est la seule trace de son fichier : elle n'est purgée qu'après l'effacement du fichier
-- (revoked_at posé par la fonction notify). Sinon le rapport resterait sur le serveur sans limite de durée.
-- Seule la ligne « share_link » change par rapport à la version d'origine.
create or replace function signaltrack_private.purge_expired() returns void
language plpgsql security definer set search_path = '' as $$
begin
  delete from signaltrack.tracked_device where deleted_at < now() - interval '30 days';
  delete from signaltrack.alert_rule where deleted_at < now() - interval '30 days';
  delete from signaltrack.session_note where deleted_at < now() - interval '30 days';
  delete from signaltrack.journal_event where deleted_at < now() - interval '30 days' or occurred_at < now() - interval '400 days';
  delete from signaltrack.app_device where deleted_at < now() - interval '30 days';
  delete from signaltrack.sentinel_event where occurred_at < now() - interval '30 days';
  delete from signaltrack.share_link where revoked_at is not null and expires_at < now() - interval '7 days';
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
