// Store en mémoire pour les tests des fonctions serveur.
import type { AppDevice, NotificationStatus, NotifState, Platform, Receiver, SentinelEvent, ShareLink, Store, TrackedDevice, User } from "../_signaltrack_shared/store.ts";

export class MemoryStore implements Store {
  users = new Map<string, User & { jwt: string }>();
  devices = new Map<string, AppDevice>();
  tracked = new Map<string, TrackedDevice>();
  tokens = new Map<string, { user_id: string; platform: Platform; token: string }>();
  heartbeats = new Map<string, { battery: number | null; charging: boolean | null; version: string | null }>();
  sightings: { tracked: string; sentinel: string; seenAt: number }[] = [];
  events: (SentinelEvent & { idempotency_key: string })[] = [];
  statusRows: (NotificationStatus & { user_id: string; error?: string })[] = [];
  settings = new Map<string, Record<string, unknown>>();
  objects = new Map<string, number>();
  links: ShareLink[] = [];
  providerTokenRows: { user_id: string; provider: "apple" | "google"; token: string }[] = [];
  deletionRequests: { email: string; tokenHash: string; expiresAt: string; used: boolean }[] = [];
  limits = new Map<string, number>();
  now = () => Date.now();
  private seq = 0;

  id(): string {
    this.seq++;
    return `00000000-0000-4000-8000-${this.seq.toString(16).padStart(12, "0")}`;
  }

  addUser(email: string): User & { jwt: string } {
    const u = { id: this.id(), email, jwt: `jwt-${email}` };
    this.users.set(u.id, u);
    return u;
  }

  addDevice(userId: string, platform: Platform, role: "sentinel" | "receiver", name: string, room: string | null = null): AppDevice {
    const d = { id: this.id(), user_id: userId, platform, role, name, room, deleted_at: null };
    this.devices.set(d.id, d);
    return d;
  }

  addTracked(userId: string, name: string): TrackedDevice {
    const t = { id: this.id(), user_id: userId, display_name: name, deleted_at: null };
    this.tracked.set(t.id, t);
    return t;
  }

  async getUser(jwt: string) {
    return [...this.users.values()].find((u) => u.jwt === jwt) ?? null;
  }
  async rateLimit(key: string, limit: number) {
    const n = (this.limits.get(key) ?? 0) + 1;
    this.limits.set(key, n);
    return n <= limit;
  }
  async appDevice(id: string) { return this.devices.get(id) ?? null; }
  async trackedDevice(id: string) { return this.tracked.get(id) ?? null; }
  async upsertPushToken(deviceId: string, userId: string, platform: Platform, token: string) {
    this.tokens.set(deviceId, { user_id: userId, platform, token });
  }
  async deletePushToken(deviceId: string) { this.tokens.delete(deviceId); }
  async recordHeartbeat(deviceId: string, battery: number | null, charging: boolean | null, version: string | null) {
    this.heartbeats.set(deviceId, { battery, charging, version });
  }
  async seenByOtherSentinel(tracked: string, sentinel: string, withinSeconds: number) {
    return this.sightings.some((s) => s.tracked === tracked && s.sentinel !== sentinel && this.now() - s.seenAt < withinSeconds * 1000);
  }
  async insertEvent(e: Omit<SentinelEvent, "id"> & { idempotency_key: string }) {
    const existing = this.events.find((x) => x.user_id === e.user_id && x.idempotency_key === e.idempotency_key);
    if (existing) return { event: existing, duplicate: true };
    const event = { ...e, id: this.id() };
    this.events.push(event);
    return { event, duplicate: false };
  }
  async event(id: string) { return this.events.find((e) => e.id === id) ?? null; }
  async receivers(userId: string, exclude: string | null): Promise<Receiver[]> {
    return [...this.tokens.entries()]
      .filter(([id, t]) => t.user_id === userId && id !== exclude && !this.devices.get(id)?.deleted_at)
      .map(([id, t]) => ({ device_id: id, platform: t.platform, token: t.token }));
  }
  async setStatus(eventId: string, target: string, state: NotifState, error?: string) {
    const existing = this.statusRows.find((s) => s.event_id === eventId && s.target_device_id === target);
    const updated_at = new Date(this.now()).toISOString();
    if (existing) {
      Object.assign(existing, { state, error, updated_at });
      return existing.id;
    }
    const row = { id: this.id(), event_id: eventId, target_device_id: target, state, updated_at, error, user_id: (await this.event(eventId))!.user_id };
    this.statusRows.push(row);
    return row.id;
  }
  async statuses(eventId: string) { return this.statusRows.filter((s) => s.event_id === eventId); }
  async confirmNotification(id: string, userId: string) {
    const row = this.statusRows.find((s) => s.id === id && s.user_id === userId);
    if (!row) return false;
    row.state = "confirmed";
    return true;
  }
  async unconfirmedEvents(olderThanSeconds: number) {
    const cutoff = new Date(this.now() - olderThanSeconds * 1000).toISOString();
    const ids = [...new Set(this.statusRows.map((s) => s.event_id))];
    return ids.filter((id) => {
      const list = this.statusRows.filter((s) => s.event_id === id);
      return list.every((s) => (s.state === "sent" || s.state === "failed") && s.updated_at < cutoff);
    });
  }
  acked = new Set<string>();
  relaunched = new Set<string>();
  relaunchable: string[] = [];
  async acknowledgeEvent(notificationId: string, userId: string) {
    const row = this.statusRows.find((s) => s.id === notificationId && s.user_id === userId);
    if (row) this.acked.add(row.event_id);
  }
  async eventsToRelaunch() { return this.relaunchable.filter((id) => !this.acked.has(id) && !this.relaunched.has(id)); }
  async markRelaunched(eventId: string) { this.relaunched.add(eventId); }
  async userEmail(userId: string) { return this.users.get(userId)?.email ?? null; }
  async userSettings(userId: string) { return this.settings.get(userId) ?? {}; }
  async objectSize(path: string) { return this.objects.get(path) ?? null; }
  async activeShareLinks(userId: string) {
    return this.links.filter((l) => l.user_id === userId && !l.revoked_at && Date.parse(l.expires_at) > this.now()).length;
  }
  async insertShareLink(userId: string, path: string, expiresAt: string) {
    const link = { id: this.id(), user_id: userId, storage_path: path, expires_at: expiresAt, revoked_at: null };
    this.links.push(link);
    return link;
  }
  async signedUrl(path: string, ttl: number) { return `https://storage.test/${path}?ttl=${ttl}`; }
  async shareLink(id: string) { return this.links.find((l) => l.id === id) ?? null; }
  async expiredShareLinks() {
    return this.links.filter((l) => !l.revoked_at && Date.parse(l.expires_at) <= this.now());
  }
  async hasActiveLink(path: string) {
    return this.links.some((l) => l.storage_path === path && !l.revoked_at && Date.parse(l.expires_at) > this.now());
  }
  async revokeShareLink(id: string) {
    const l = this.links.find((x) => x.id === id);
    if (l) l.revoked_at = new Date(this.now()).toISOString();
  }
  async deleteObject(path: string) { this.objects.delete(path); }
  async saveProviderToken(userId: string, provider: "apple" | "google", token: string) {
    this.providerTokenRows = this.providerTokenRows.filter((r) => !(r.user_id === userId && r.provider === provider));
    this.providerTokenRows.push({ user_id: userId, provider, token });
  }
  async providerTokens(userId: string) {
    return this.providerTokenRows.filter((r) => r.user_id === userId).map(({ provider, token }) => ({ provider, token }));
  }
  async deleteUserObjects(userId: string) {
    for (const k of [...this.objects.keys()]) if (k.startsWith(`${userId}/`)) this.objects.delete(k);
  }
  erasedUsers: string[] = [];
  async eraseUserData(userId: string) {
    this.erasedUsers.push(userId);
  }
  async deleteProviderTokens(userId: string) {
    this.providerTokenRows = this.providerTokenRows.filter((r) => r.user_id !== userId);
  }
  endedSessions: string[] = [];
  otherApps = new Set<string>();
  async usedByOtherApps(userId: string) { return this.otherApps.has(userId); }
  async deleteUser(userId: string) {
    for (const [key, u] of this.users) if (u.id === userId) this.users.delete(key);
  }
  async endSessions(userId: string) {
    this.endedSessions.push(userId);
  }
  async userIdByEmail(email: string) { return [...this.users.values()].find((u) => u.email === email)?.id ?? null; }
  async createDeletionRequest(email: string, tokenHash: string, expiresAt: string) {
    this.deletionRequests.push({ email, tokenHash, expiresAt, used: false });
  }
  async consumeDeletionRequest(tokenHash: string) {
    const r = this.deletionRequests.find((x) => x.tokenHash === tokenHash && !x.used && Date.parse(x.expiresAt) > this.now());
    if (!r) return null;
    r.used = true;
    return r.email;
  }
  async versionPolicy(platform: Platform) {
    return platform === "android" ? { min_supported: "1.0.0", latest: "1.1.0" } : { min_supported: "1.0.0", latest: "1.0.0" };
  }
}
