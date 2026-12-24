-- Le serveur d'authentification est commun à plusieurs applications : la suppression d'un compte SignalTrack
-- garde l'utilisateur. Ses sessions sont fermées pour qu'un autre téléphone ne renvoie pas les données effacées.
create function signaltrack.end_sessions(p_user uuid) returns void
language sql security definer set search_path = '' as $$
  delete from auth.sessions where user_id = p_user
$$;
revoke all on function signaltrack.end_sessions(uuid) from public, anon, authenticated;
grant execute on function signaltrack.end_sessions(uuid) to service_role;
