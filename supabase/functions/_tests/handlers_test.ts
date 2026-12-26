// Tests des fonctions serveur : deno test supabase/functions/_tests
import { assert, assertEquals } from "./assert.ts";
import { MemoryStore } from "./memory_store.ts";
import { SupabaseStore } from "../_signaltrack_shared/supabase_store.ts";
import type { Deps } from "../_signaltrack_shared/handlers.ts";
import * as h from "../_signaltrack_shared/handlers.ts";
import type { PushMessage, PushResult, PushSender } from "../_signaltrack_shared/push.ts";
import type { Email, EmailSender } from "../_signaltrack_shared/email.ts";
import { route } from "../_signaltrack_shared/http.ts";
import { decryptSecret, encryptSecret, sha256Hex } from "../_signaltrack_shared/crypto.ts";

class FakePush implements PushSender {
  sent: { platform: string; token: string; message: PushMessage }[] = [];
  failFor = new Set<string>();
  invalid = new Set<string>();
  async send(platform: "android" | "ios", token: string, message: PushMessage): Promise<PushResult> {
    this.sent.push({ platform, token, message });
    if (this.invalid.has(token)) return { ok: false, error: "apns:Unregistered", invalidToken: true };
    if (this.failFor.has(token)) return { ok: false, error: "fcm:UNAVAILABLE", invalidToken: false };
    return { ok: true };
  }
}

class FakeEmail implements EmailSender {
  outbox: Email[] = [];
  async send(email: Email) {
    this.outbox.push(email);
    return true;
  }
}

function setup() {
  const store = new MemoryStore();
  let clock = Date.parse("2027-03-14T14:00:00Z");
  store.now = () => clock;
  const push = new FakePush();
  const email = new FakeEmail();
  const fetched: { url: string; body: string }[] = [];
  const deps: Deps = {
    store, push, email,
    config: {
      notifySecret: "s3cret-notify-value",
      tokenEncryptionKey: "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8",
      publicSiteUrl: "https://signaltrack.test",
      apple: null, google: null,
      fallbackAfterSeconds: 120,
    },
    fetch: (async (url: string | URL | Request, init?: RequestInit) => {
      fetched.push({ url: String(url), body: String(init?.body ?? "") });
      return new Response("{}", { status: 200 });
    }) as typeof fetch,
    now: () => clock,
  };
  const alice = store.addUser("alice@test.dev");
  const salon = store.addDevice(alice.id, "android", "sentinel", "Tél. salon", "Salon");
  const cuisine = store.addDevice(alice.id, "android", "sentinel", "Tél. cuisine", "Cuisine");
  const phone = store.addDevice(alice.id, "ios", "receiver", "Mon iPhone");
  const keys = store.addTracked(alice.id, "Clés");
  store.tokens.set(phone.id, { user_id: alice.id, platform: "ios", token: "ios-token-0000000001" });
  return { store, push, email, deps, alice, salon, cuisine, phone, keys, fetched, advance: (ms: number) => { clock += ms; } };
}

function req(method: string, body?: unknown, headers: Record<string, string> = {}, url = "https://fn.test/x") {
  return new Request(url, { method, body: body === undefined ? undefined : JSON.stringify(body), headers: { "content-type": "application/json", ...headers } });
}
const auth = (jwt: string, extra: Record<string, string> = {}) => ({ Authorization: `Bearer ${jwt}`, ...extra });

Deno.test("sans session : 401 au format d'erreur unique", async () => {
  const t = setup();
  const res = await route(["POST"], (r) => h.heartbeat(r, t.deps))(req("POST", {}));
  assertEquals(res.status, 401);
  assertEquals((await res.json()).error.code, "unauthorized");
});

Deno.test("méthode non autorisée : 405", async () => {
  const res = await route(["POST"], () => Promise.resolve(new Response()))(req("GET"));
  assertEquals(res.status, 405);
});

Deno.test("register-push-token : enregistre le jeton du téléphone de l'utilisateur", async () => {
  const t = setup();
  const res = await h.registerPushToken(req("POST", { app_device_id: t.salon.id, platform: "android", token: "fcm-token-abcdefghij" }, auth(t.alice.jwt)), t.deps);
  assertEquals(res.status, 204);
  assertEquals(t.store.tokens.get(t.salon.id)?.token, "fcm-token-abcdefghij");
});

Deno.test("register-push-token : refuse le téléphone d'un autre utilisateur", async () => {
  const t = setup();
  const bob = t.store.addUser("bob@test.dev");
  const res = await route(["POST"], (r) => h.registerPushToken(r, t.deps))(
    req("POST", { app_device_id: t.salon.id, platform: "android", token: "fcm-token-abcdefghij" }, auth(bob.jwt)));
  assertEquals(res.status, 404);
});

Deno.test("heartbeat : limité à 1 par minute et par téléphone", async () => {
  const t = setup();
  const call = () => route(["POST"], (r) => h.heartbeat(r, t.deps))(req("POST", { app_device_id: t.salon.id, battery_percent: 80 }, auth(t.alice.jwt)));
  assertEquals((await call()).status, 204);
  assertEquals(t.store.heartbeats.get(t.salon.id)?.battery, 80);
  assertEquals((await call()).status, 429);
});

Deno.test("sentinel-event : idempotent grâce à l'en-tête Idempotency-Key", async () => {
  const t = setup();
  const body = { sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "recovered", occurred_at: "2027-03-14T13:59:00Z" };
  const first = await h.sentinelEvent(req("POST", body, auth(t.alice.jwt, { "Idempotency-Key": "evt-0001-abc" })), t.deps);
  const again = await h.sentinelEvent(req("POST", body, auth(t.alice.jwt, { "Idempotency-Key": "evt-0001-abc" })), t.deps);
  assertEquals(first.status, 201);
  assertEquals(again.status, 200);
  assertEquals((await first.json()).event_id, (await again.json()).event_id);
  assertEquals(t.store.events.length, 1);
});

Deno.test("sentinel-event : perte supprimée si une autre sentinelle voit l'appareil (F-ROM-05)", async () => {
  const t = setup();
  t.store.sightings.push({ tracked: t.keys.id, sentinel: t.cuisine.id, seenAt: t.deps.now() - 20_000 });
  const res = await h.sentinelEvent(req("POST",
    { sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z" },
    auth(t.alice.jwt, { "Idempotency-Key": "evt-lost-0001" })), t.deps);
  assertEquals(res.status, 200);
  assertEquals((await res.json()).reason, "seen_by_other_sentinel");
  assertEquals(t.store.events.length, 0);
});

Deno.test("sentinel-event : validations", async () => {
  const t = setup();
  const call = (body: unknown, key = "evt-valid-0001") =>
    route(["POST"], (r) => h.sentinelEvent(r, t.deps))(req("POST", body, auth(t.alice.jwt, { "Idempotency-Key": key })));
  assertEquals((await call({ sentinel_device_id: t.phone.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z" })).status, 422, "un récepteur n'est pas une sentinelle");
  assertEquals((await call({ sentinel_device_id: t.salon.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z" })).status, 422, "appareil requis");
  assertEquals((await call({ sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2030-01-01T00:00:00Z" })).status, 422, "date future");
  assertEquals((await call({ sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "sentinel_offline", occurred_at: "2027-03-14T14:00:00Z" })).status, 400, "type réservé au serveur");
  const noKey = await route(["POST"], (r) => h.sentinelEvent(r, t.deps))(req("POST", {}, auth(t.alice.jwt)));
  assertEquals(noKey.status, 400);
});

Deno.test("notify : push aux récepteurs, sauf à la sentinelle émettrice, message sans identifiant brut", async () => {
  const t = setup();
  t.store.tokens.set(t.salon.id, { user_id: t.alice.id, platform: "android", token: "fcm-salon-0000001" });
  const { event } = await t.store.insertEvent({ user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "k-notify-1" });
  const res = await h.notify(req("POST", { event_id: event.id }, { "X-Notify-Secret": "s3cret-notify-value" }), t.deps);
  assertEquals((await res.json()).sent, 1);
  assertEquals(t.push.sent.length, 1);
  assertEquals(t.push.sent[0].token, "ios-token-0000000001");
  assert(t.push.sent[0].message.body.includes("Clés"));
  assert(t.push.sent[0].message.body.includes("Salon"));
  assert(t.push.sent[0].message.data.notification_id, "identifiant de confirmation joint");
  assertEquals(t.email.outbox.length, 0);
});

Deno.test("notify : secret obligatoire", async () => {
  const t = setup();
  const res = await route(["POST"], (r) => h.notify(r, t.deps))(req("POST", { event_id: t.keys.id }, { "X-Notify-Secret": "faux" }));
  assertEquals(res.status, 401);
});

Deno.test("notify : mode discret sans nom d'appareil", async () => {
  const t = setup();
  t.store.settings.set(t.alice.id, { discreet_notifications: true });
  const { event } = await t.store.insertEvent({ user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "k-discreet" });
  await h.deliver(event.id, t.deps);
  assert(!t.push.sent[0].message.body.includes("Clés"));
  assertEquals(t.push.sent[0].message.data.tracked_device_id, undefined);
});

Deno.test("notify : échec du push pour tous → e-mail de repli immédiat ; jeton invalide supprimé (F-SEN-11)", async () => {
  const t = setup();
  t.push.invalid.add("ios-token-0000000001");
  const { event } = await t.store.insertEvent({ user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "k-fail" });
  const result = await h.deliver(event.id, t.deps);
  assertEquals(result.sent, 0);
  assertEquals(result.emailed, true);
  assertEquals(t.email.outbox[0].to, "alice@test.dev");
  assert(!t.store.tokens.has(t.phone.id), "jeton invalide purgé");
});

Deno.test("repli après 2 min sans confirmation, une seule fois ; pas de repli si confirmé", async () => {
  const t = setup();
  const e1 = (await t.store.insertEvent({ user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "k-sweep-1" })).event;
  const e2 = (await t.store.insertEvent({ user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "recovered", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "k-sweep-2" })).event;
  await h.deliver(e1.id, t.deps);
  await h.deliver(e2.id, t.deps);
  const statusE2 = (await t.store.statuses(e2.id))[0];
  await h.ackNotification(req("POST", { notification_id: statusE2.id }, auth(t.alice.jwt)), t.deps);
  t.advance(60_000);
  assertEquals(await h.sweepFallbacks(t.deps), 0, "trop tôt");
  t.advance(90_000);
  assertEquals(await h.sweepFallbacks(t.deps), 1, "seul l'événement non confirmé déclenche l'e-mail");
  assertEquals(await h.sweepFallbacks(t.deps), 0, "un seul e-mail par événement");
});

Deno.test("repli désactivable dans les réglages", async () => {
  const t = setup();
  t.store.settings.set(t.alice.id, { email_fallback: false });
  t.push.failFor.add("ios-token-0000000001");
  const { event } = await t.store.insertEvent({ user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id, type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "k-nofallback" });
  assertEquals((await h.deliver(event.id, t.deps)).emailed, false);
  assertEquals(t.email.outbox.length, 0);
});

Deno.test("share-link : création, plafond, révocation (F-SHR-02, F-SHR-03, F-SHR-06)", async () => {
  const t = setup();
  const path = `${t.alice.id}/11111111-2222-4333-8444-555555555555.pdf`;
  t.store.objects.set(path, 120_000);
  const res = await h.createShareLink(req("POST", { storage_path: path, ttl: "7d" }, auth(t.alice.jwt)), t.deps);
  assertEquals(res.status, 201);
  const link = await res.json();
  assertEquals(Date.parse(link.expires_at) - t.deps.now(), 7 * 86_400_000);
  const del = await h.revokeShareLink(req("DELETE", undefined, auth(t.alice.jwt)), t.deps, link.id);
  assertEquals(del.status, 204);
  assert(!t.store.objects.has(path), "le fichier est supprimé : l'URL signée ne fonctionne plus");

  const other = `${t.store.addUser("bob@x.dev").id}/11111111-2222-4333-8444-555555555555.pdf`;
  t.store.objects.set(other, 10);
  const forbidden = await route(["POST"], (r) => h.createShareLink(r, t.deps))(req("POST", { storage_path: other, ttl: "1h" }, auth(t.alice.jwt)));
  assertEquals(forbidden.status, 404, "pas de lien vers le dossier d'un autre utilisateur");

  t.store.objects.set(path, 11 * 1024 * 1024);
  const tooBig = await route(["POST"], (r) => h.createShareLink(r, t.deps))(req("POST", { storage_path: path, ttl: "1h" }, auth(t.alice.jwt)));
  assertEquals(tooBig.status, 413);
});

Deno.test("min-version et ping", async () => {
  const t = setup();
  const v = await h.minVersion(req("GET", undefined, {}, "https://fn.test/min-version?platform=android"), t.deps);
  assertEquals((await v.json()).latest, "1.1.0");
  const bad = await route(["GET"], (r) => h.minVersion(r, t.deps))(req("GET", undefined, {}, "https://fn.test/min-version?platform=web"));
  assertEquals(bad.status, 400);
  assertEquals((await h.ping(req("GET", undefined, { "x-forwarded-for": "203.0.113.7" }), t.deps)).status, 204);
});

Deno.test("suppression de compte : données effacées et identifiant supprimé", async () => {
  const t = setup();
  t.store.objects.set(`${t.alice.id}/a.pdf`, 1);
  await t.store.saveProviderToken(t.alice.id, "google", await encryptSecret("google-refresh-token", t.deps.config.tokenEncryptionKey!));
  const noConfirm = await route(["POST"], (r) => h.accountDelete(r, t.deps))(req("POST", {}, auth(t.alice.jwt)));
  assertEquals(noConfirm.status, 400);
  const res = await h.accountDelete(req("POST", { confirmation: "DELETE" }, auth(t.alice.jwt)), t.deps);
  assertEquals(res.status, 202);
  assertEquals(t.store.erasedUsers, [t.alice.id]);
  assertEquals(t.store.providerTokenRows, []);
  assert(![...t.store.users.values()].some((u) => u.id === t.alice.id));
  assertEquals(t.store.objects.size, 0);
  assert(t.fetched.some((f) => f.url.startsWith("https://oauth2.googleapis.com/revoke?token=google-refresh-token")));
  assertEquals(t.email.outbox.at(-1)?.subject, "SignalTrack : compte supprimé");
});

Deno.test("jeton Google confié par l'application : chiffré, puis révoqué à la suppression", async () => {
  const t = setup();
  const res = await h.appleToken(req("POST", { provider: "google", token: "google-access-token" }, auth(t.alice.jwt)), t.deps);
  assertEquals(res.status, 204);
  assert(t.store.providerTokenRows[0].token !== "google-access-token");
  await h.accountDelete(req("POST", { confirmation: "DELETE" }, auth(t.alice.jwt)), t.deps);
  assert(t.fetched.some((f) => f.url.startsWith("https://oauth2.googleapis.com/revoke?token=google-access-token")));
});

Deno.test("effacement des données : confirmation exigée, fichiers effacés, compte conservé", async () => {
  const t = setup();
  const noConfirm = await route(["POST"], (r) => h.dataErase(r, t.deps))(req("POST", {}, auth(t.alice.jwt)));
  assertEquals(noConfirm.status, 400);
  const res = await h.dataErase(req("POST", { confirmation: "DELETE" }, auth(t.alice.jwt)), t.deps);
  assertEquals(res.status, 200);
  assertEquals(t.store.erasedUsers, [t.alice.id]);
  assertEquals(t.store.endedSessions, []);
});

Deno.test("suppression hors application : réponse identique avec ou sans compte, lien à usage unique", async () => {
  const t = setup();
  const unknown = await h.deletionRequest(req("POST", { email: "personne@test.dev" }), t.deps);
  const known = await h.deletionRequest(req("POST", { email: "Alice@Test.dev" }), t.deps);
  assertEquals(unknown.status, 202);
  assertEquals(known.status, 202);
  assertEquals(await unknown.json(), await known.json());
  assertEquals(t.email.outbox.length, 1, "un e-mail seulement pour le compte existant");
  const token = t.email.outbox[0].text.match(/token=([A-Za-z0-9_-]+)/)![1];
  assertEquals(await h.confirmDeletion(token, t.deps), true);
  assertEquals(t.store.erasedUsers.length, 1);
  assertEquals(await h.confirmDeletion(token, t.deps), false, "lien à usage unique");
  assertEquals(await h.confirmDeletion("x", t.deps), false);
});

Deno.test("chiffrement des jetons de fournisseur", async () => {
  const key = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8";
  const sealed = await encryptSecret("refresh-abc", key);
  assert(!sealed.includes("refresh-abc"));
  assertEquals(await decryptSecret(sealed, key), "refresh-abc");
  assertEquals((await sha256Hex("abc")).slice(0, 8), "ba7816bf");
});

Deno.test("suppression de compte : identifiant gardé si une autre application s'en sert", async () => {
  const t = setup();
  t.store.otherApps.add(t.alice.id);
  const res = await h.accountDelete(req("POST", { confirmation: "DELETE" }, auth(t.alice.jwt)), t.deps);
  assertEquals(res.status, 202);
  assertEquals(t.store.erasedUsers, [t.alice.id]);
  assertEquals(t.store.endedSessions, [t.alice.id]);
  assert([...t.store.users.values()].some((u) => u.id === t.alice.id));
});

Deno.test("relance : un échec n'arrête pas les autres et sera retenté", async () => {
  const t = setup();
  const { event } = await t.store.insertEvent({
    user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id,
    type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "relaunch-1",
  });
  t.store.relaunchable = ["absent", event.id];
  assertEquals(await h.sweepRelaunches(t.deps), 1);
  assertEquals([...t.store.relaunched], [event.id]);
});

Deno.test("stockage : un échec de suppression n'est pas ignoré", async () => {
  const store = new SupabaseStore("http://localhost", "key");
  const fail = { data: null, error: { message: "x" } };
  // deno-lint-ignore no-explicit-any
  (store as any).db = { storage: { from: () => ({ list: () => Promise.resolve(fail), remove: () => Promise.resolve(fail) }) } };
  for (const call of [() => store.deleteObject("u/f.pdf"), () => store.deleteUserObjects("u")]) {
    let failed = false;
    await call().catch(() => failed = true);
    assert(failed, "erreur avalée");
  }
});

Deno.test("relance après l'e-mail de repli : pas de second e-mail", async () => {
  const t = setup();
  const { event } = await t.store.insertEvent({
    user_id: t.alice.id, sentinel_device_id: t.salon.id, tracked_device_id: t.keys.id,
    type: "lost", occurred_at: "2027-03-14T14:00:00Z", idempotency_key: "relaunch-mail",
  });
  await h.deliver(event.id, t.deps);
  t.advance(150_000);
  assertEquals(await h.sweepFallbacks(t.deps), 1);
  await h.deliver(event.id, t.deps);
  t.advance(150_000);
  assertEquals(await h.sweepFallbacks(t.deps), 0);
  assertEquals(t.email.outbox.length, 1);
});

Deno.test("un lien expiré : son fichier est effacé, sauf s'il a un autre lien valable", async () => {
  const t = setup();
  t.store.objects.set("a/old.csv", 1);
  t.store.objects.set("a/both.csv", 1);
  const past = new Date(t.deps.now() - 1000).toISOString();
  const future = new Date(t.deps.now() + 3600_000).toISOString();
  await t.store.insertShareLink(t.alice.id, "a/old.csv", past);
  await t.store.insertShareLink(t.alice.id, "a/both.csv", past);
  await t.store.insertShareLink(t.alice.id, "a/both.csv", future);
  assertEquals(await h.sweepExpiredShares(t.deps), 1);
  assertEquals([...t.store.objects.keys()], ["a/both.csv"]);
  assertEquals(await h.sweepExpiredShares(t.deps), 0);
});
