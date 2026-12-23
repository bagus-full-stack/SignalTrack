-- Fonctions serveur : sentinelles, perte agrégée, dernière détection, purge, limitation de débit.
begin;
select plan(12);

select tests.create_supabase_user('erin');
select tests.authenticate_as('erin');
insert into public.tracked_device (id, user_id, display_name)
values ('00000000-0000-4000-8000-0000000e0001', tests.get_supabase_uid('erin'), 'Clés');
insert into public.app_device (id, user_id, platform, role, name, room, last_heartbeat_at) values
  ('00000000-0000-4000-8000-0000000e00d1', tests.get_supabase_uid('erin'), 'android', 'sentinel', 'Tél. salon', 'Salon', now() - interval '20 minutes'),
  ('00000000-0000-4000-8000-0000000e00d2', tests.get_supabase_uid('erin'), 'android', 'sentinel', 'Tél. cuisine', 'Cuisine', now());
insert into public.device_sighting (tracked_device_id, sentinel_device_id, user_id, seen_at, proximity) values
  ('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d1', tests.get_supabase_uid('erin'), now() - interval '10 minutes', 1),
  ('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d2', tests.get_supabase_uid('erin'), now() - interval '30 seconds', 0);

select is((select room from public.last_seen where tracked_device_id = '00000000-0000-4000-8000-0000000e0001'), 'Cuisine',
  'la dernière détection vient de la sentinelle la plus récente');
select ok(public.seen_by_other_sentinel('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d1', 60),
  'une autre sentinelle voit l''appareil : pas de perte');
select ok(not public.seen_by_other_sentinel('00000000-0000-4000-8000-0000000e0001', '00000000-0000-4000-8000-0000000e00d2', 60),
  'aucune autre sentinelle récente : la perte est confirmée');

select tests.authenticate_as_service_role();
select is(private.detect_silent_sentinels(), 1, 'la sentinelle silencieuse depuis 20 min est signalée');
select is(private.detect_silent_sentinels(), 0, 'un seul événement par silence');

select ok(private.hit_rate_limit('test:erin', 2, 3600), '1er appel autorisé');
select ok(private.hit_rate_limit('test:erin', 2, 3600), '2e appel autorisé');
select ok(not private.hit_rate_limit('test:erin', 2, 3600), '3e appel refusé');

-- Fermeture des sessions à la suppression du compte, réservée au serveur.
reset role;
insert into auth.sessions (id, user_id, created_at, updated_at) values (gen_random_uuid(), tests.get_supabase_uid('erin'), now(), now());
select tests.authenticate_as_service_role();
select public.end_sessions(tests.get_supabase_uid('erin'));
reset role;
select is((select count(*)::int from auth.sessions where user_id = tests.get_supabase_uid('erin')), 0, 'les sessions sont fermées');
select tests.authenticate_as_service_role();
select ok(not has_function_privilege('authenticated', 'public.end_sessions(uuid)', 'execute'), 'end_sessions interdit aux clients');
select ok(not has_function_privilege('anon', 'public.end_sessions(uuid)', 'execute'), 'end_sessions interdit aux anonymes');

-- Purge selon la rétention choisie (7 jours).
insert into public.user_setting (user_id, data) values (tests.get_supabase_uid('erin'), '{"retention_days": 7}');
insert into public.measurement_minute (tracked_device_id, minute, user_id, rssi_avg, rssi_min, rssi_max, samples) values
  ('00000000-0000-4000-8000-0000000e0001', date_trunc('minute', now() - interval '10 days'), tests.get_supabase_uid('erin'), -60, -62, -58, 30),
  ('00000000-0000-4000-8000-0000000e0001', date_trunc('minute', now() - interval '1 day'), tests.get_supabase_uid('erin'), -60, -62, -58, 30);
select private.purge_expired();
select is((select count(*)::int from public.measurement_minute), 1, 'seules les mesures de moins de 7 jours restent');

select * from finish();
rollback;
