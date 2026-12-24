-- Isolation des données entre utilisateurs (S-09, F-SYN-05, R-13).
begin;
select plan(16);

select tests.create_supabase_user('alice');
select tests.create_supabase_user('bob');

select tests.rls_enabled('signaltrack');

-- Alice crée ses données.
select tests.authenticate_as('alice');
insert into signaltrack.tracked_device (id, user_id, display_name)
values ('00000000-0000-4000-8000-00000000a001', tests.get_supabase_uid('alice'), 'Clés');
insert into signaltrack.app_device (id, user_id, platform, role, name)
values ('00000000-0000-4000-8000-00000000a0d1', tests.get_supabase_uid('alice'), 'android', 'sentinel', 'Salon');
select lives_ok(
  $$ insert into signaltrack.alert_rule (id, user_id, tracked_device_id, type, loss_delay_s)
     values ('00000000-0000-4000-8000-00000000a0a1', tests.get_supabase_uid('alice'), '00000000-0000-4000-8000-00000000a001', 'loss', 60) $$,
  'alice crée une règle sur son appareil');
select is((select count(*)::int from signaltrack.tracked_device), 1, 'alice voit son appareil');

-- Bob ne voit ni ne modifie rien chez Alice.
select tests.authenticate_as('bob');
select is_empty($$ select * from signaltrack.tracked_device $$, 'bob ne voit pas les appareils d''alice');
select is_empty($$ select * from signaltrack.alert_rule $$, 'bob ne voit pas les règles d''alice');
select is_empty($$ select * from signaltrack.app_device $$, 'bob ne voit pas les téléphones d''alice');
update signaltrack.tracked_device set display_name = 'Piraté';
delete from signaltrack.tracked_device;
select throws_ok(
  $$ insert into signaltrack.tracked_device (id, user_id, display_name)
     values (gen_random_uuid(), tests.get_supabase_uid('alice'), 'Intrus') $$,
  '42501', null, 'bob ne peut pas écrire au nom d''alice');

-- Bob ne peut pas rattacher ses lignes à un appareil d'Alice.
select throws_ok(
  $$ insert into signaltrack.alert_rule (id, user_id, tracked_device_id, type, loss_delay_s)
     values (gen_random_uuid(), tests.get_supabase_uid('bob'), '00000000-0000-4000-8000-00000000a001', 'loss', 60) $$,
  '42501', null, 'bob ne peut pas viser l''appareil d''alice');
insert into signaltrack.tracked_device (id, user_id, display_name)
values ('00000000-0000-4000-8000-00000000b001', tests.get_supabase_uid('bob'), 'Casque');
select throws_ok(
  $$ insert into signaltrack.device_sighting (tracked_device_id, sentinel_device_id, user_id, seen_at)
     values ('00000000-0000-4000-8000-00000000b001', '00000000-0000-4000-8000-00000000a0d1', tests.get_supabase_uid('bob'), now()) $$,
  '42501', null, 'bob ne peut pas utiliser la sentinelle d''alice');

-- Tables en lecture seule pour les clients.
select throws_ok(
  $$ insert into signaltrack.sentinel_event (user_id, type, occurred_at, idempotency_key)
     values (tests.get_supabase_uid('bob'), 'lost', now(), 'client-forged-1') $$,
  '42501', null, 'un client ne crée pas d''événement de sentinelle directement');
select throws_ok(
  $$ insert into signaltrack.share_link (user_id, storage_path, expires_at)
     values (tests.get_supabase_uid('bob'), 'x', now() + interval '1 day') $$,
  '42501', null, 'un client ne crée pas de lien de partage directement');

-- Les données d'Alice sont intactes.
select tests.authenticate_as('alice');
select is((select display_name from signaltrack.tracked_device where id = '00000000-0000-4000-8000-00000000a001'), 'Clés',
  'les tentatives de bob n''ont rien modifié');

-- Stockage : un dossier par utilisateur.
select lives_ok(
  format($$ insert into storage.objects (bucket_id, name) values ('signaltrack-exports', '%s/rapport.pdf') $$, tests.get_supabase_uid('alice')),
  'alice dépose un fichier dans son dossier');
select throws_ok(
  format($$ insert into storage.objects (bucket_id, name) values ('signaltrack-exports', '%s/rapport.pdf') $$, tests.get_supabase_uid('bob')),
  '42501', null, 'alice ne dépose rien dans le dossier de bob');

-- Lecture publique de la politique de versions.
select tests.clear_authentication();
select isnt_empty($$ select * from signaltrack.app_version_policy $$, 'la version minimale est lisible sans compte');
select is_empty($$ select * from signaltrack.tracked_device $$, 'aucune donnée sans session');

select * from finish();
rollback;
