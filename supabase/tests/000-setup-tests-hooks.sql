-- Outils de test communs (exécuté en premier par `supabase test db`, ordre alphabétique).
-- Crée des utilisateurs de test et simule leur session, sans dépendance réseau.
create extension if not exists pgtap with schema extensions;

create schema if not exists tests;
grant usage on schema tests to anon, authenticated, service_role;

create or replace function tests.create_supabase_user(identifier text, email text default null)
returns uuid language plpgsql security definer set search_path = auth, public as $$
declare uid uuid := gen_random_uuid();
begin
  insert into auth.users (id, email, raw_user_meta_data)
  values (uid, coalesce(email, identifier || '@test.signaltrack.dev'), jsonb_build_object('test_identifier', identifier));
  return uid;
end $$;

create or replace function tests.get_supabase_uid(identifier text) returns uuid
language sql stable security definer set search_path = auth, public as $$
  select id from auth.users where raw_user_meta_data ->> 'test_identifier' = identifier limit 1
$$;

create or replace function tests.authenticate_as(identifier text) returns void
language plpgsql as $$
declare uid uuid := tests.get_supabase_uid(identifier);
begin
  if uid is null then raise exception 'unknown test user %', identifier; end if;
  perform set_config('role', 'authenticated', true);
  perform set_config('request.jwt.claim.sub', uid::text, true);
  perform set_config('request.jwt.claims', json_build_object('sub', uid, 'role', 'authenticated')::text, true);
end $$;

create or replace function tests.authenticate_as_service_role() returns void language plpgsql as $$
begin
  perform set_config('role', 'service_role', true);
  perform set_config('request.jwt.claim.sub', '', true);
  perform set_config('request.jwt.claims', '{"role":"service_role"}', true);
end $$;

create or replace function tests.clear_authentication() returns void language plpgsql as $$
begin
  perform set_config('role', 'anon', true);
  perform set_config('request.jwt.claim.sub', '', true);
  perform set_config('request.jwt.claims', '{"role":"anon"}', true);
end $$;

-- Vrai si toutes les tables du schéma ont la RLS activée.
create or replace function tests.rls_enabled(schema_name text) returns text language sql as $$
  select ok(
    not exists (
      select 1 from pg_class c join pg_namespace n on n.oid = c.relnamespace
       where n.nspname = schema_name and c.relkind = 'r' and not c.relrowsecurity),
    'RLS activée sur toutes les tables du schéma ' || schema_name)
$$;

grant execute on all functions in schema tests to anon, authenticated, service_role;

-- pg_prove exige un plan dans chaque fichier, y compris celui des outils.
select plan(1);
select pass('outils de test chargés');
select * from finish();
