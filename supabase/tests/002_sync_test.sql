-- Synchronisation : la dernière modification gagne (F-SYN-03, F-SYN-04, annexes A.2).
begin;
select plan(11);

select tests.create_supabase_user('carol');
select tests.create_supabase_user('dave');
select tests.authenticate_as('carol');

select is(
  signaltrack.sync_push('tracked_device', jsonb_build_array(jsonb_build_object(
    'id', '00000000-0000-4000-8000-0000000c0001', 'display_name', 'Clés',
    'modified_at', '2026-01-01T10:00:00Z'))),
  1, 'insertion d''une nouvelle ligne');

select is(
  signaltrack.sync_push('tracked_device', jsonb_build_array(jsonb_build_object(
    'id', '00000000-0000-4000-8000-0000000c0001', 'display_name', 'Ancien nom',
    'modified_at', '2026-01-01T09:00:00Z'))),
  0, 'une modification plus ancienne, synchronisée en retard, est ignorée');
select is((select display_name from signaltrack.tracked_device), 'Clés', 'le nom récent est conservé');

select is(
  signaltrack.sync_push('tracked_device', jsonb_build_array(jsonb_build_object(
    'id', '00000000-0000-4000-8000-0000000c0001', 'display_name', 'Clés maison',
    'modified_at', '2026-01-01T11:00:00Z'))),
  1, 'une modification plus récente remplace la précédente');

-- Horloge de téléphone en avance : l'horodatage est ramené à l'heure du serveur.
select signaltrack.sync_push('tracked_device', jsonb_build_array(jsonb_build_object(
  'id', '00000000-0000-4000-8000-0000000c0002', 'display_name', 'Futur',
  'modified_at', (now() + interval '2 days')::text)));
select ok((select modified_at <= now() + interval '5 minutes' from signaltrack.tracked_device
            where id = '00000000-0000-4000-8000-0000000c0002'), 'horodatage futur borné');

-- Le user_id est toujours celui de la session, quoi qu'envoie le téléphone.
select signaltrack.sync_push('alert_rule', jsonb_build_array(jsonb_build_object(
  'id', '00000000-0000-4000-8000-0000000c00a1', 'user_id', tests.get_supabase_uid('dave'),
  'tracked_device_id', '00000000-0000-4000-8000-0000000c0001', 'type', 'threshold', 'threshold_dbm', -75,
  'modified_at', '2026-01-01T11:00:00Z')));
select is((select user_id from signaltrack.alert_rule), tests.get_supabase_uid('carol'), 'user_id forcé à l''utilisateur connecté');

select throws_ok($$ select signaltrack.sync_push('sentinel_event', '[]'::jsonb) $$, '22023', null,
  'les tables non synchronisables sont refusées');

-- Suppression logique propagée.
select signaltrack.sync_push('tracked_device', jsonb_build_array(jsonb_build_object(
  'id', '00000000-0000-4000-8000-0000000c0002', 'display_name', 'Futur',
  'modified_at', (now() + interval '1 minute')::text, 'deleted_at', now()::text)));
select ok((select deleted_at is not null from signaltrack.tracked_device where id = '00000000-0000-4000-8000-0000000c0002'),
  'la suppression logique est enregistrée');

-- Reprise paginée sans perte.
select is((select count(*)::int from signaltrack.sync_pull('tracked_device', null, null, 1)), 1, 'page de 1 ligne');
select is(
  (select count(*)::int from signaltrack.sync_pull('tracked_device',
     (select (p ->> 'updated_at')::timestamptz from signaltrack.sync_pull('tracked_device', null, null, 1) p),
     (select p ->> '_cursor_id' from signaltrack.sync_pull('tracked_device', null, null, 1) p), 10)),
  1, 'la page suivante contient la seconde ligne');

select tests.authenticate_as('dave');
select is((select count(*)::int from signaltrack.sync_pull('tracked_device', null, null, 500)), 0, 'dave ne reçoit pas les lignes de carol');

select * from finish();
rollback;
