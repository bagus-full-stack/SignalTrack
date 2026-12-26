// Implémentation de Store sur Supabase (clé de service, côté serveur uniquement).
import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2.49.4";
import type { AppDevice, NotificationStatus, NotifState, Platform, Receiver, SentinelEvent, ShareLink, Store, TrackedDevice, User } from "./store.ts";

function check<T>(r: { data: T; error: { message: string; code?: string } | null }): T {
  if (r.error) throw new Error(`db:${r.error.code ?? ""}`);
  return r.data;
}

export class SupabaseStore implements Store {
  // Sans types générés : le schéma est nommé, les lignes restent non typées.
  // deno-lint-ignore no-explicit-any
  private db: SupabaseClient<any, "signaltrack", any>;

  constructor(url: string, serviceRoleKey: string) {
    this.db = createClient(url, serviceRoleKey, { db: { schema: "signaltrack" }, auth: { persistSession: false, autoRefreshToken: false } });
  }

  async getUser(jwt: string): Promise<User | null> {
    const { data, error } = await this.db.auth.getUser(jwt);
    if (error || !data.user) return null;
    return { id: data.user.id, email: data.user.email ?? null };
  }

  async rateLimit(key: string, limit: number, windowSeconds: number): Promise<boolean> {
    return check(await this.db.schema("signaltrack_private").rpc("hit_rate_limit", { p_key: key, p_limit: limit, p_window_seconds: windowSeconds })) as boolean;
  }

  async appDevice(id: string): Promise<AppDevice | null> {
    return check(await this.db.from("app_device").select("id,user_id,platform,role,name,room,deleted_at").eq("id", id).maybeSingle());
  }

  async trackedDevice(id: string): Promise<TrackedDevice | null> {
    return check(await this.db.from("tracked_device").select("id,user_id,display_name,deleted_at").eq("id", id).maybeSingle());
  }

  async upsertPushToken(deviceId: string, userId: string, platform: Platform, token: string) {
    check(await this.db.from("device_token").upsert({ app_device_id: deviceId, user_id: userId, platform, token }));
  }

  async deletePushToken(deviceId: string) {
    check(await this.db.from("device_token").delete().eq("app_device_id", deviceId));
  }

  async recordHeartbeat(deviceId: string, battery: number | null, charging: boolean | null, appVersion: string | null) {
    const patch: Record<string, unknown> = { last_heartbeat_at: new Date().toISOString() };
    if (battery !== null) patch.battery_percent = battery;
    if (charging !== null) patch.charging = charging;
    if (appVersion !== null) patch.app_version = appVersion;
    check(await this.db.from("app_device").update(patch).eq("id", deviceId));
  }

  async seenByOtherSentinel(trackedDeviceId: string, sentinelId: string, withinSeconds: number) {
    return check(await this.db.rpc("seen_by_other_sentinel", { p_device: trackedDeviceId, p_sentinel: sentinelId, p_within_seconds: withinSeconds })) as boolean;
  }

  async insertEvent(e: Omit<SentinelEvent, "id"> & { idempotency_key: string }) {
    const inserted = await this.db.from("sentinel_event").insert(e).select("id,user_id,sentinel_device_id,tracked_device_id,type,occurred_at").maybeSingle();
    if (inserted.error?.code === "23505") {
      const existing = check(await this.db.from("sentinel_event").select("id,user_id,sentinel_device_id,tracked_device_id,type,occurred_at")
        .eq("user_id", e.user_id).eq("idempotency_key", e.idempotency_key).single());
      return { event: existing as SentinelEvent, duplicate: true };
    }
    return { event: check(inserted) as SentinelEvent, duplicate: false };
  }

  async event(id: string) {
    return check(await this.db.from("sentinel_event").select("id,user_id,sentinel_device_id,tracked_device_id,type,occurred_at").eq("id", id).maybeSingle()) as SentinelEvent | null;
  }

  async receivers(userId: string, excludeDeviceId: string | null): Promise<Receiver[]> {
    let q = this.db.from("device_token").select("app_device_id,platform,token,app_device!inner(deleted_at)").eq("user_id", userId).is("app_device.deleted_at", null);
    if (excludeDeviceId) q = q.neq("app_device_id", excludeDeviceId);
    const rows = check(await q) as { app_device_id: string; platform: Platform; token: string }[];
    return rows.map((r) => ({ device_id: r.app_device_id, platform: r.platform, token: r.token }));
  }

  async setStatus(eventId: string, targetDeviceId: string, state: NotifState, error?: string): Promise<string> {
    const event = await this.event(eventId);
    const row = check(await this.db.from("notification_status")
      .upsert({ event_id: eventId, target_device_id: targetDeviceId, user_id: event!.user_id, state, error: error ?? null }, { onConflict: "event_id,target_device_id" })
      .select("id").single()) as { id: string };
    return row.id;
  }

  async statuses(eventId: string): Promise<NotificationStatus[]> {
    return check(await this.db.from("notification_status").select("id,event_id,target_device_id,state,updated_at").eq("event_id", eventId)) as NotificationStatus[];
  }

  async confirmNotification(id: string, userId: string) {
    const rows = check(await this.db.from("notification_status").update({ state: "confirmed" }).eq("id", id).eq("user_id", userId).select("id")) as unknown[];
    return rows.length > 0;
  }

  async unconfirmedEvents(olderThanSeconds: number): Promise<string[]> {
    const cutoff = new Date(Date.now() - olderThanSeconds * 1000).toISOString();
    const since = new Date(Date.now() - 3600_000).toISOString();
    const rows = check(await this.db.from("notification_status").select("event_id,state,updated_at").gte("updated_at", since)) as
      { event_id: string; state: NotifState; updated_at: string }[];
    const byEvent = new Map<string, { state: NotifState; updated_at: string }[]>();
    for (const r of rows) byEvent.set(r.event_id, [...(byEvent.get(r.event_id) ?? []), r]);
    return [...byEvent.entries()]
      .filter(([, list]) => list.every((s) => s.state === "sent" || s.state === "failed") && list.every((s) => s.updated_at < cutoff))
      .map(([id]) => id);
  }

  async acknowledgeEvent(notificationId: string, userId: string) {
    const rows = check(await this.db.from("notification_status").select("event_id").eq("id", notificationId).eq("user_id", userId)) as { event_id: string }[];
    if (rows[0]) check(await this.db.from("sentinel_event").update({ acked_at: new Date().toISOString() }).eq("id", rows[0].event_id));
  }

  async eventsToRelaunch(): Promise<string[]> {
    const since = new Date(Date.now() - 3600_000).toISOString();
    const rows = check(await this.db.from("sentinel_event").select("id,user_id,created_at").gte("created_at", since)
      .is("acked_at", null).is("relaunched_at", null)) as { id: string; user_id: string; created_at: string }[];
    const due: string[] = [];
    for (const r of rows) {
      const minutes = Number((await this.userSettings(r.user_id)).ack_relaunch_min ?? 0);
      if (minutes > 0 && Date.parse(r.created_at) <= Date.now() - minutes * 60_000) due.push(r.id);
    }
    return due;
  }

  async markRelaunched(eventId: string) {
    check(await this.db.from("sentinel_event").update({ relaunched_at: new Date().toISOString() }).eq("id", eventId));
  }

  async userEmail(userId: string) {
    const { data } = await this.db.auth.admin.getUserById(userId);
    return data.user?.email ?? null;
  }

  async userSettings(userId: string) {
    const row = check(await this.db.from("user_setting").select("data").eq("user_id", userId).maybeSingle()) as { data: Record<string, unknown> } | null;
    return row?.data ?? {};
  }

  async objectSize(path: string) {
    const [folder, file] = path.split("/");
    const { data, error } = await this.db.storage.from("signaltrack-exports").list(folder, { search: file, limit: 1 });
    if (error || !data?.length) return null;
    return Number(data[0].metadata?.size ?? 0);
  }

  async activeShareLinks(userId: string) {
    const { count, error } = await this.db.from("share_link").select("id", { count: "exact", head: true })
      .eq("user_id", userId).is("revoked_at", null).gt("expires_at", new Date().toISOString());
    if (error) throw new Error("db");
    return count ?? 0;
  }

  async insertShareLink(userId: string, path: string, expiresAt: string) {
    return check(await this.db.from("share_link").insert({ user_id: userId, storage_path: path, expires_at: expiresAt }).select("*").single()) as ShareLink;
  }

  async signedUrl(path: string, ttlSeconds: number) {
    const { data, error } = await this.db.storage.from("signaltrack-exports").createSignedUrl(path, ttlSeconds);
    if (error || !data) throw new Error("storage");
    return data.signedUrl;
  }

  async shareLink(id: string) {
    return check(await this.db.from("share_link").select("*").eq("id", id).maybeSingle()) as ShareLink | null;
  }

  async expiredShareLinks() {
    return check(await this.db.from("share_link").select("*").is("revoked_at", null).lt("expires_at", new Date().toISOString()).limit(100)) as ShareLink[];
  }

  async hasActiveLink(path: string) {
    const rows = check(await this.db.from("share_link").select("id").eq("storage_path", path).is("revoked_at", null)
      .gt("expires_at", new Date().toISOString()).limit(1)) as unknown[];
    return rows.length > 0;
  }

  async revokeShareLink(id: string) {
    check(await this.db.from("share_link").update({ revoked_at: new Date().toISOString() }).eq("id", id));
  }

  async deleteObject(path: string) {
    const { error } = await this.db.storage.from("signaltrack-exports").remove([path]);
    if (error) throw new Error("storage");
  }

  async saveProviderToken(userId: string, provider: "apple" | "google", encryptedToken: string) {
    check(await this.db.schema("signaltrack_private").from("provider_token").upsert({ user_id: userId, provider, refresh_token: encryptedToken, updated_at: new Date().toISOString() }));
  }

  async providerTokens(userId: string) {
    const rows = check(await this.db.schema("signaltrack_private").from("provider_token").select("provider,refresh_token").eq("user_id", userId)) as { provider: "apple" | "google"; refresh_token: string }[];
    return rows.map((r) => ({ provider: r.provider, token: r.refresh_token }));
  }

  async deleteUserObjects(userId: string) {
    const bucket = this.db.storage.from("signaltrack-exports");
    const { data, error } = await bucket.list(userId, { limit: 1000 });
    if (error) throw new Error("storage");
    if (data.length && (await bucket.remove(data.map((f) => `${userId}/${f.name}`))).error) throw new Error("storage");
  }

  async eraseUserData(userId: string) {
    // Enfants avant parents ; le compte et ses jetons de fournisseur sont conservés.
    const tables = ["notification_status", "sentinel_event", "sighting_history", "device_sighting", "measurement_minute", "session_note",
      "alert_rule", "journal_event", "line_probe", "line_episode", "share_link", "device_token", "tracked_device",
      "app_device", "user_setting"];
    for (const table of tables) {
      const { error } = await this.db.from(table).delete().eq("user_id", userId);
      if (error) throw new Error(`erase_${table}`);
    }
  }

  async deleteProviderTokens(userId: string) {
    const { error } = await this.db.schema("signaltrack_private").from("provider_token").delete().eq("user_id", userId);
    if (error) throw new Error("erase_provider_token");
  }

  async usedByOtherApps(userId: string) {
    const { data, error } = await this.db.rpc("used_by_other_apps", { p_user: userId });
    if (error) throw new Error("used_by_other_apps");
    return data !== false;
  }

  async deleteUser(userId: string) {
    const { error } = await this.db.auth.admin.deleteUser(userId);
    if (error) throw new Error("delete_user");
  }

  async endSessions(userId: string) {
    const { error } = await this.db.rpc("end_sessions", { p_user: userId });
    if (error) throw new Error("end_sessions");
  }

  async userIdByEmail(email: string) {
    // Recherche par page : l'API d'administration ne filtre pas par adresse.
    for (let page = 1; page <= 50; page++) {
      const { data, error } = await this.db.auth.admin.listUsers({ page, perPage: 1000 });
      if (error) throw new Error("auth_list");
      const found = data.users.find((u) => u.email?.toLowerCase() === email);
      if (found) return found.id;
      if (data.users.length < 1000) return null;
    }
    return null;
  }

  async createDeletionRequest(email: string, tokenHash: string, expiresAt: string) {
    check(await this.db.schema("signaltrack_private").from("deletion_request").insert({ email, token_hash: tokenHash, expires_at: expiresAt }));
  }

  async consumeDeletionRequest(tokenHash: string) {
    const rows = check(await this.db.schema("signaltrack_private").from("deletion_request").update({ confirmed_at: new Date().toISOString() })
      .eq("token_hash", tokenHash).is("confirmed_at", null).gt("expires_at", new Date().toISOString()).select("email")) as { email: string }[];
    return rows[0]?.email ?? null;
  }

  async versionPolicy(platform: Platform) {
    return check(await this.db.from("app_version_policy").select("min_supported,latest").eq("platform", platform).maybeSingle()) as
      { min_supported: string; latest: string } | null;
  }
}
