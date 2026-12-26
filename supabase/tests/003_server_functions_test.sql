-- Fonctions serveur : sentinelles, perte agrégée, dernière détection, purge, limitation de débit.
begin;
select plan(16);

select tests.create_supabase_user('erin');
select tests.authenticate_as('erin');
insert into signaltrack.tracked_device (id, user_id, display_name)
values ('00000000-0000-4000-8000-0000000e0001', tests.get_supabase_uid('erin'), 'Clés');
insert into signaltrack.app_device (id, user_id, platform, role, name, room, last_heartbeat_at) values
  ('00000000-0000-4000-8000-0000000e00d1', tests.get_supabase_uid('erin'), 'android', 'sentinel', 'Tél. salon', 'Salon', now() - interval '20 minutes'),
  ('00000000-0000-4000-8000-0000000e00d2', tests.get_supabase_uid('erin'), 'android', 'sentinel', 'Tél. cuisine', 'Cuisine', now());
insert into signaltrack.device_sighting (tracked_device_id, sentinel_device_id, user_id, seen_at, proximity) values
  ('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d1', tests.get_supabase_uid('erin'), now() - interval '10 minutes', 1),
  ('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d2', tests.get_supabase_uid('erin'), now() - interval '30 seconds', 0);

select is((select room from signaltrack.last_seen where tracked_device_id = '00000000-0000-4000-8000-0000000e0001'), 'Cuisine',
  'la dernière détection vient de la sentinelle la plus récente');
select ok(signaltrack.seen_by_other_sentinel('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d1', 60),
  'une autre sentinelle voit l''appareil : pas de perte');
select ok(not signaltrack.seen_by_other_sentinel('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d2', 60),
  'aucune autre sentinelle récente : la perte est confirmée');

select tests.authenticate_as_service_role();
select is(signaltrack_private.detect_silent_sentinels(), 1, 'la sentinelle silencieuse depuis 20 min est signalée');
select is(signaltrack_private.detect_silent_sentinels(), 0, 'un seul événement par silence');

select ok(signaltrack_private.hit_rate_limit('test:erin', 2, 3600), '1er appel autorisé');
select ok(signaltrack_private.hit_rate_limit('test:erin', 2, 3600), '2e appel autorisé');
select ok(not signaltrack_private.hit_rate_limit('test:erin', 2, 3600), '3e appel refusé');

-- Fermeture des sessions à la suppression du compte, réservée au serveur.
reset role;
insert into auth.sessions (id, user_id, created_at, updated_at) values (gen_random_uuid(), tests.get_supabase_uid('erin'), now(), now());
select tests.authenticate_as_service_role();
select signaltrack.end_sessions(tests.get_supabase_uid('erin'));
reset role;
select is((select count(*)::int from auth.sessions where user_id = tests.get_supabase_uid('erin')), 0, 'les sessions sont fermées');
select tests.authenticate_as_service_role();
select ok(not has_function_privilege('authenticated', 'signaltrack.end_sessions(uuid)', 'execute'), 'end_sessions interdit aux clients');
select ok(not has_function_privilege('anon', 'signaltrack.end_sessions(uuid)', 'execute'), 'end_sessions interdit aux anonymes');

-- L'identifiant commun n'est supprimé que si aucune autre application ne s'en sert.
select ok(not signaltrack.used_by_other_apps(tests.get_supabase_uid('erin')), 'aucune autre application');
reset role;
create table public.other_app_profile (user_id uuid);
insert into public.other_app_profile values (tests.get_supabase_uid('erin'));
select tests.authenticate_as_service_role();
select ok(signaltrack.used_by_other_apps(tests.get_supabase_uid('erin')), 'données dans une autre application');
select ok(not has_function_privilege('authenticated', 'signaltrack.used_by_other_apps(uuid)', 'execute'), 'used_by_other_apps interdit aux clients');

-- Purge selon la rétention choisie (7 jours).
insert into signaltrack.user_setting (user_id, data) values (tests.get_supabase_uid('erin'), '{"retention_days": 7}');
insert into signaltrack.measurement_minute (tracked_device_id, minute, user_id, rssi_avg, rssi_min, rssi_max, samples) values
  ('00000000-0000-4000-8000-0000000e0001', date_trunc('minute', now() - interval '10 days'), tests.get_supabase_uid('erin'), -60, -62, -58, 30),
  ('00000000-0000-4000-8000-0000000e0001', date_trunc('minute', now() - interval '1 day'), tests.get_supabase_uid('erin'), -60, -62, -58, 30);
select signaltrack_private.purge_expired();
select is((select count(*)::int from signaltrack.measurement_minute), 1, 'seules les mesures de moins de 7 jours restent');

-- La ligne d'un lien expiré reste tant que son fichier n'a pas été effacé (revoked_at).
reset role;
insert into signaltrack.share_link (user_id, storage_path, created_at, expires_at, revoked_at)
select tests.get_supabase_uid('erin'), tests.get_supabase_uid('erin') || '/' || gen_random_uuid() || '.csv', now() - interval '9 days', now() - interval '8 days', r
from unnest(array[null, now()]) r;
select signaltrack_private.purge_expired();
select is((select count(*)::int from signaltrack.share_link where revoked_at is null), 1, 'seul le lien au fichier effacé est purgé');

select * from finish();
rollback;
