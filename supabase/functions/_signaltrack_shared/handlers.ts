// Logique des fonctions serveur, indépendante de Supabase pour être testée en mémoire.
import { bearer, HttpError, json, noContent, readJson, v } from "./http.ts";
import type { EventType, Platform, Store, User } from "./store.ts";
import type { PushMessage, PushSender } from "./push.ts";
import type { EmailSender } from "./email.ts";
import { decryptSecret, encryptSecret, importEcPrivateKey, randomToken, safeEqual, sha256Hex, signJwt } from "./crypto.ts";

export interface Config {
  notifySecret: string;
  tokenEncryptionKey: string | null;
  publicSiteUrl: string;
  apple: { teamId: string; keyId: string; clientId: string; privateKey: string } | null;
  google: { clientId: string; clientSecret: string } | null;
  /** Délai sans confirmation avant l'e-mail de repli (F-SEN-11), 2 min par défaut. */
  fallbackAfterSeconds: number;
}

export interface Deps {
  store: Store;
  push: PushSender;
  email: EmailSender;
  config: Config;
  fetch: typeof fetch;
  now: () => number;
}

async function requireUser(req: Request, store: Store): Promise<User> {
  const user = await store.getUser(bearer(req));
  if (!user) throw new HttpError(401, "unauthorized", "Session invalide ou expirée");
  return user;
}

async function limit(store: Store, key: string, max: number, windowSeconds: number) {
  if (!(await store.rateLimit(key, max, windowSeconds))) {
    throw new HttpError(429, "rate_limited", "Trop de requêtes, réessayez plus tard");
  }
}

async function ownedDevice(store: Store, deviceId: string, userId: string) {
  const device = await store.appDevice(deviceId);
  if (!device || device.user_id !== userId || device.deleted_at) throw new HttpError(404, "device_not_found", "Téléphone inconnu");
  return device;
}

// --- register-push-token ------------------------------------------------------------------
export async function registerPushToken(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  await limit(d.store, `token:${user.id}`, 10, 3600);
  const body = await readJson(req);
  const deviceId = v.uuid(body, "app_device_id")!;
  const platform = v.oneOf(body, "platform", ["android", "ios"] as const);
  const token = v.string(body, "token", { min: 16, max: 4096 })!;
  const device = await ownedDevice(d.store, deviceId, user.id);
  if (device.platform !== platform) throw new HttpError(400, "invalid_payload", "Plateforme incohérente");
  await d.store.upsertPushToken(deviceId, user.id, platform, token);
  return noContent();
}

// --- heartbeat ----------------------------------------------------------------------------
export async function heartbeat(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  const body = await readJson(req);
  const deviceId = v.uuid(body, "app_device_id")!;
  await limit(d.store, `heartbeat:${deviceId}`, 1, 60);
  await ownedDevice(d.store, deviceId, user.id);
  const battery = v.int(body, "battery_percent", 0, 100, true) ?? null;
  const charging = typeof body.charging === "boolean" ? body.charging : null;
  const version = v.string(body, "app_version", { max: 20, optional: true }) ?? null;
  await d.store.recordHeartbeat(deviceId, battery, charging, version);
  return noContent();
}

// --- sentinel-event -----------------------------------------------------------------------
const CLIENT_EVENTS = ["lost", "recovered", "threshold_crossed", "low_battery", "line_outage", "line_restored"] as const;

export async function sentinelEvent(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  await limit(d.store, `event:${user.id}`, 60, 3600);
  const key = req.headers.get("Idempotency-Key");
  if (!key || key.length < 8 || key.length > 200) throw new HttpError(400, "invalid_payload", "En-tête Idempotency-Key requis");
  const body = await readJson(req);
  const sentinelId = v.uuid(body, "sentinel_device_id")!;
  const trackedId = v.uuid(body, "tracked_device_id", true) ?? null;
  const type = v.oneOf(body, "type", CLIENT_EVENTS);
  const occurredAt = v.isoDate(body, "occurred_at");
  if (Date.parse(occurredAt) > d.now() + 5 * 60_000) throw new HttpError(422, "invalid_event", "Date d'événement dans le futur");

  const sentinel = await ownedDevice(d.store, sentinelId, user.id);
  if (sentinel.role !== "sentinel" && type !== "line_outage" && type !== "line_restored") {
    throw new HttpError(422, "invalid_event", "Ce téléphone n'est pas une sentinelle");
  }
  if (["lost", "recovered", "threshold_crossed"].includes(type) && !trackedId) {
    throw new HttpError(422, "invalid_event", "tracked_device_id requis pour ce type");
  }
  if (trackedId) {
    const tracked = await d.store.trackedDevice(trackedId);
    if (!tracked || tracked.user_id !== user.id || tracked.deleted_at) throw new HttpError(404, "device_not_found", "Appareil inconnu");
    // Perte agrégée (F-ROM-05) : une autre sentinelle voit encore l'appareil, pas de perte.
    if (type === "lost") {
      const settings = await d.store.userSettings(user.id);
      const delay = Number(settings.loss_delay_s ?? 60);
      if (await d.store.seenByOtherSentinel(trackedId, sentinelId, Math.min(Math.max(delay, 10), 600))) {
        return json(200, { suppressed: true, reason: "seen_by_other_sentinel" });
      }
    }
  }
  const { event, duplicate } = await d.store.insertEvent({
    user_id: user.id,
    sentinel_device_id: sentinelId,
    tracked_device_id: trackedId,
    type,
    occurred_at: occurredAt,
    idempotency_key: key,
  });
  return json(duplicate ? 200 : 201, { event_id: event.id });
}

// --- ack-notification ---------------------------------------------------------------------
export async function ackNotification(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  const body = await readJson(req);
  const id = v.uuid(body, "notification_id")!;
  if (!(await d.store.confirmNotification(id, user.id))) throw new HttpError(404, "notification_not_found", "Notification inconnue");
  // « seen » : accusé de l'utilisateur, qui arrête la relance (F-SEN-10).
  if (body.seen === true) await d.store.acknowledgeEvent(id, user.id);
  return noContent();
}

// --- notify (interne) ---------------------------------------------------------------------
const MESSAGES: Record<EventType, (device: string, sentinel: string) => { title: string; body: string }> = {
  lost: (dv, s) => ({ title: "Appareil hors de portée", body: `${dv} n'est plus détecté par ${s}.` }),
  recovered: (dv, s) => ({ title: "Appareil retrouvé", body: `${dv} est de nouveau détecté par ${s}.` }),
  threshold_crossed: (dv, s) => ({ title: "Signal faible", body: `${dv} s'éloigne de ${s}.` }),
  sentinel_offline: (_dv, s) => ({ title: "Sentinelle hors ligne", body: `${s} ne donne plus de nouvelles depuis 15 minutes.` }),
  low_battery: (_dv, s) => ({ title: "Batterie faible", body: `La batterie de ${s} passe sous 20 %.` }),
  line_outage: (_dv, s) => ({ title: "Connexion coupée", body: `${s} signale une coupure de la connexion.` }),
  line_restored: (_dv, s) => ({ title: "Connexion rétablie", body: `${s} signale le retour de la connexion.` }),
};

const MESSAGES_EN: typeof MESSAGES = {
  lost: (dv, s) => ({ title: "Device out of range", body: `${dv} is no longer detected by ${s}.` }),
  recovered: (dv, s) => ({ title: "Device found", body: `${dv} is detected by ${s} again.` }),
  threshold_crossed: (dv, s) => ({ title: "Weak signal", body: `${dv} is moving away from ${s}.` }),
  sentinel_offline: (_dv, s) => ({ title: "Sentinel offline", body: `No news from ${s} for 15 minutes.` }),
  low_battery: (_dv, s) => ({ title: "Low battery", body: `Battery of ${s} is below 20%.` }),
  line_outage: (_dv, s) => ({ title: "Connection lost", body: `${s} reports a connection outage.` }),
  line_restored: (_dv, s) => ({ title: "Connection restored", body: `${s} reports the connection is back.` }),
};

export async function buildMessage(eventId: string, d: Deps): Promise<{ message: PushMessage; userId: string; sentinelId: string | null } | null> {
  const event = await d.store.event(eventId);
  if (!event) return null;
  const settings = await d.store.userSettings(event.user_id);
  const discreet = settings.discreet_notifications === true;
  const tracked = event.tracked_device_id ? await d.store.trackedDevice(event.tracked_device_id) : null;
  const sentinel = event.sentinel_device_id ? await d.store.appDevice(event.sentinel_device_id) : null;
  const en = isEnglish(settings);
  const deviceName = discreet || !tracked ? (en ? "A tracked device" : "Un appareil suivi") : tracked.display_name;
  const sentinelName = sentinel
    ? (sentinel.room ? (en ? `the ${sentinel.room} sentinel` : `la sentinelle ${sentinel.room}`) : sentinel.name)
    : (en ? "your sentinel" : "votre sentinelle");
  const text = (en ? MESSAGES_EN : MESSAGES)[event.type](deviceName, sentinelName);
  return {
    userId: event.user_id,
    sentinelId: event.sentinel_device_id,
    message: {
      ...text,
      data: {
        type: event.type,
        event_id: event.id,
        occurred_at: event.occurred_at,
        ...(tracked && !discreet ? { tracked_device_id: tracked.id } : {}),
      },
    },
  };
}

export async function notify(req: Request, d: Deps): Promise<Response> {
  if (!safeEqual(req.headers.get("X-Notify-Secret") ?? "", d.config.notifySecret) || !d.config.notifySecret) {
    throw new HttpError(401, "unauthorized", "Secret invalide");
  }
  const body = await readJson(req);
  if (body.sweep === true) return json(200, {
      emailed: await sweepFallbacks(d),
      relaunched: await sweepRelaunches(d),
      shares_removed: await sweepExpiredShares(d),
    });
  const eventId = v.uuid(body, "event_id")!;
  return json(200, await deliver(eventId, d));
}

export async function deliver(eventId: string, d: Deps) {
  const built = await buildMessage(eventId, d);
  if (!built) throw new HttpError(404, "event_not_found", "Événement inconnu");
  const receivers = await d.store.receivers(built.userId, built.sentinelId);
  // Une relance réécrit les états : la marque « e-mail envoyé » doit survivre, sinon l'e-mail repart.
  const emailed_to = (await d.store.statuses(eventId)).find((s) => s.state === "email_sent")?.target_device_id;
  let sent = 0;
  for (const r of receivers) {
    const statusId = await d.store.setStatus(eventId, r.device_id, "queued");
    const message = { ...built.message, data: { ...built.message.data, notification_id: statusId } };
    const result = await d.push.send(r.platform, r.token, message);
    if (result.ok) {
      sent++;
      await d.store.setStatus(eventId, r.device_id, "sent");
    } else {
      await d.store.setStatus(eventId, r.device_id, "failed", result.error);
      if (result.invalidToken) await d.store.deletePushToken(r.device_id);
    }
  }
  if (emailed_to) await d.store.setStatus(eventId, emailed_to, "email_sent");
  let emailed = false;
  // Échec pour tous les récepteurs (ou aucun récepteur) : e-mail de repli immédiat.
  if (sent === 0) emailed = await sendFallbackEmail(eventId, built.userId, built.message, d);
  return { receivers: receivers.length, sent, emailed };
}

/** Langue choisie, sinon langue effective du téléphone (F-UX-05). */
function isEnglish(settings: Record<string, unknown>): boolean {
  return (settings.language ?? settings.ui_language) === "en";
}

async function sendFallbackEmail(eventId: string, userId: string, message: PushMessage, d: Deps): Promise<boolean> {
  const settings = await d.store.userSettings(userId);
  if (settings.email_fallback === false) return false;
  if (!(await d.store.rateLimit(`email:${userId}`, 10, 86_400))) return false;
  const statuses = await d.store.statuses(eventId);
  if (statuses.some((s) => s.state === "email_sent" || s.state === "confirmed")) return false;
  const to = await d.store.userEmail(userId);
  if (!to) return false;
  const ok = await d.email.send({
    to,
    subject: `SignalTrack : ${message.title}`,
    text: isEnglish(settings)
      ? `${message.body}\n\nTime: ${new Date(message.data.occurred_at).toUTCString()}\n\n` +
        "You receive this e-mail because the notification could not be delivered to your phones. " +
        "You can turn this fallback off in the app settings."
      : `${message.body}\n\nHeure : ${new Date(message.data.occurred_at).toUTCString()}\n\n` +
        "Vous recevez cet e-mail car la notification n'a pas pu être remise sur vos téléphones. " +
        "Vous pouvez désactiver ce repli dans les réglages de l'application.",
  });
  if (ok) {
    const target = statuses[0]?.target_device_id;
    if (target) await d.store.setStatus(eventId, target, "email_sent");
  }
  return ok;
}

/** Relance unique d'une alerte sans accusé après le délai choisi (F-SEN-10). */
export async function sweepRelaunches(d: Deps): Promise<number> {
  let relaunched = 0;
  for (const eventId of await d.store.eventsToRelaunch()) {
    // Marqué après l'envoi : un échec est retenté au balayage suivant et n'arrête pas les autres.
    try {
      await deliver(eventId, d);
      await d.store.markRelaunched(eventId);
      relaunched++;
    } catch (e) {
      console.error("relaunch_failed", e instanceof Error ? e.name : typeof e);
    }
  }
  return relaunched;
}

/** Repli après 2 minutes sans confirmation (F-SEN-11), appelé chaque minute par pg_cron. */
export async function sweepFallbacks(d: Deps): Promise<number> {
  let emailed = 0;
  for (const eventId of await d.store.unconfirmedEvents(d.config.fallbackAfterSeconds)) {
    try {
      const built = await buildMessage(eventId, d);
      if (built && await sendFallbackEmail(eventId, built.userId, built.message, d)) emailed++;
    } catch (e) {
      console.error("fallback_failed", e instanceof Error ? e.name : typeof e);
    }
  }
  return emailed;
}

// --- share-link ---------------------------------------------------------------------------
const TTL: Record<string, number> = { "1h": 3600, "24h": 86_400, "7d": 7 * 86_400, "30d": 30 * 86_400 };

/** Efface les fichiers des liens expirés : la purge SQL ne supprime que les lignes, 7 jours plus tard. */
export async function sweepExpiredShares(d: Deps): Promise<number> {
  let removed = 0;
  for (const link of await d.store.expiredShareLinks()) {
    try {
      // Un même fichier peut avoir un autre lien encore valable.
      if (!(await d.store.hasActiveLink(link.storage_path))) {
        await d.store.deleteObject(link.storage_path);
        removed++;
      }
      await d.store.revokeShareLink(link.id);
    } catch (e) {
      console.error("share_cleanup_failed", e instanceof Error ? e.name : typeof e);
    }
  }
  return removed;
}

export async function createShareLink(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  await limit(d.store, `share:${user.id}`, 20, 3600);
  const body = await readJson(req);
  const path = v.string(body, "storage_path", { min: 10, max: 200 })!;
  const ttl = v.oneOf(body, "ttl", ["1h", "24h", "7d", "30d"] as const);
  if (!path.startsWith(`${user.id}/`) || !/^[0-9a-f-]{36}\/[0-9a-f-]{36}\.(pdf|csv|json)$/.test(path)) {
    throw new HttpError(404, "file_not_found", "Fichier introuvable");
  }
  const size = await d.store.objectSize(path);
  if (size === null) throw new HttpError(404, "file_not_found", "Fichier introuvable");
  if (size > 10 * 1024 * 1024) throw new HttpError(413, "file_too_large", "Rapport supérieur à 10 Mo");
  if ((await d.store.activeShareLinks(user.id)) >= 20) throw new HttpError(409, "link_limit_reached", "20 liens actifs au maximum");
  const expiresAt = new Date(d.now() + TTL[ttl] * 1000).toISOString();
  const link = await d.store.insertShareLink(user.id, path, expiresAt);
  const url = await d.store.signedUrl(path, TTL[ttl]);
  return json(201, { id: link.id, url, expires_at: expiresAt });
}

export async function revokeShareLink(req: Request, d: Deps, id: string): Promise<Response> {
  const user = await requireUser(req, d.store);
  const link = await d.store.shareLink(id);
  if (!link || link.user_id !== user.id) throw new HttpError(404, "link_not_found", "Lien inconnu");
  // Supprimer le fichier invalide immédiatement l'URL signée (F-SHR-03).
  await d.store.deleteObject(link.storage_path);
  await d.store.revokeShareLink(id);
  return noContent();
}

// --- min-version, ping --------------------------------------------------------------------
export async function minVersion(req: Request, d: Deps): Promise<Response> {
  const platform = new URL(req.url).searchParams.get("platform");
  if (platform !== "android" && platform !== "ios") throw new HttpError(400, "invalid_platform", "Plateforme inconnue");
  const policy = await d.store.versionPolicy(platform as Platform);
  if (!policy) throw new HttpError(404, "not_found", "Politique absente");
  return json(200, policy, { "Cache-Control": "public, max-age=300" });
}

function clientIp(req: Request): string {
  return (req.headers.get("x-forwarded-for") ?? "unknown").split(",")[0].trim();
}

export async function ping(req: Request, d: Deps): Promise<Response> {
  await limit(d.store, `ping:${await sha256Hex(clientIp(req))}`, 60, 60);
  return noContent();
}

// --- Jetons Apple et Google, suppression de compte ----------------------------------------
async function appleClientSecret(d: Deps): Promise<string> {
  const a = d.config.apple!;
  const iat = Math.floor(d.now() / 1000);
  return signJwt(
    { alg: "ES256", kid: a.keyId },
    { iss: a.teamId, iat, exp: iat + 300, aud: "https://appleid.apple.com", sub: a.clientId },
    await importEcPrivateKey(a.privateKey),
  );
}

/**
 * Jeton à révoquer à la suppression du compte, conservé chiffré : code d'autorisation Apple échangé
 * contre un refresh token (TN3194), ou jeton Google transmis tel quel (F-ACC-10).
 */
export async function appleToken(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  const body = await readJson(req);
  if (body.provider === "google") {
    if (!d.config.tokenEncryptionKey) throw new HttpError(503, "not_configured", "Chiffrement des jetons non configuré");
    const google = v.string(body, "token", { min: 10, max: 4000 })!;
    await d.store.saveProviderToken(user.id, "google", await encryptSecret(google, d.config.tokenEncryptionKey));
    return noContent();
  }
  if (!d.config.apple || !d.config.tokenEncryptionKey) throw new HttpError(503, "not_configured", "Sign in with Apple non configuré");
  const code = v.string(body, "authorization_code", { min: 10, max: 2000 })!;
  const res = await d.fetch("https://appleid.apple.com/auth/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: d.config.apple.clientId, client_secret: await appleClientSecret(d), code, grant_type: "authorization_code" }),
  });
  if (!res.ok) throw new HttpError(400, "apple_exchange_failed", "Code Apple refusé");
  const tokens = await res.json();
  if (typeof tokens.refresh_token !== "string") throw new HttpError(400, "apple_exchange_failed", "Réponse Apple incomplète");
  await d.store.saveProviderToken(user.id, "apple", await encryptSecret(tokens.refresh_token, d.config.tokenEncryptionKey));
  return noContent();
}

async function revokeProviderTokens(userId: string, d: Deps): Promise<string[]> {
  const failures: string[] = [];
  for (const t of await d.store.providerTokens(userId)) {
    try {
      const token = d.config.tokenEncryptionKey ? await decryptSecret(t.token, d.config.tokenEncryptionKey) : t.token;
      if (t.provider === "apple" && d.config.apple) {
        const res = await d.fetch("https://appleid.apple.com/auth/revoke", {
          method: "POST",
          headers: { "content-type": "application/x-www-form-urlencoded" },
          body: new URLSearchParams({ client_id: d.config.apple.clientId, client_secret: await appleClientSecret(d), token, token_type_hint: "refresh_token" }),
        });
        if (!res.ok) failures.push("apple");
      } else if (t.provider === "google") {
        const res = await d.fetch(`https://oauth2.googleapis.com/revoke?token=${encodeURIComponent(token)}`, { method: "POST" });
        if (!res.ok && res.status !== 400) failures.push("google");
      }
    } catch {
      failures.push(t.provider);
    }
  }
  return failures;
}

async function deleteAccount(userId: string, d: Deps) {
  const revokeFailures = await revokeProviderTokens(userId, d);
  await d.store.deleteUserObjects(userId);
  await d.store.eraseUserData(userId);
  await d.store.deleteProviderTokens(userId);
  // L'utilisateur « auth » est commun aux applications du serveur : il n'est gardé que si l'une d'elles s'en sert.
  const loginKept = await d.store.usedByOtherApps(userId);
  if (loginKept) await d.store.endSessions(userId);
  else await d.store.deleteUser(userId);
  return { revokeFailures, loginKept };
}

export async function dataErase(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  await limit(d.store, `erase:${user.id}`, 5, 86_400);
  const body = await readJson(req);
  if (body.confirmation !== "DELETE") throw new HttpError(400, "confirmation_required", "Confirmation requise");
  await d.store.deleteUserObjects(user.id);
  await d.store.eraseUserData(user.id);
  return json(200, { status: "erased" });
}

export async function accountDelete(req: Request, d: Deps): Promise<Response> {
  const user = await requireUser(req, d.store);
  await limit(d.store, `delete:${user.id}`, 3, 86_400);
  const body = await readJson(req);
  if (body.confirmation !== "DELETE") throw new HttpError(400, "confirmation_required", "Confirmation requise");
  // Lu avant la suppression : les réglages disparaissent avec le compte.
  const en = isEnglish(await d.store.userSettings(user.id));
  const { revokeFailures, loginKept } = await deleteAccount(user.id, d);
  if (user.email) {
    await d.email.send({
      to: user.email,
      subject: en ? "SignalTrack: account deleted" : "SignalTrack : compte supprimé",
      text: en
        ? `Your SignalTrack account and data have been deleted.${loginKept ? " Your login (e-mail) is kept because another service on the same server uses it." : ""} Backup copies are erased at the first server update after 30 days.`
        : `Votre compte SignalTrack et vos données ont été supprimés.${loginKept ? " Votre identifiant de connexion (e-mail) est conservé car un autre service du même serveur l'utilise." : ""} Les copies de sauvegarde sont effacées à la première mise à jour du serveur qui suit un délai de 30 jours.`,
    });
  }
  return json(202, { status: "deleted", manual_revocation: revokeFailures });
}

/** Demande de suppression hors application (page /delete-account exigée par Google Play). */
export async function deletionRequest(req: Request, d: Deps): Promise<Response> {
  const body = await readJson(req);
  const email = v.string(body, "email", { min: 5, max: 254 })!.trim().toLowerCase();
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) throw new HttpError(400, "invalid_payload", "Adresse invalide");
  // Par adresse IP avant tout : des e-mails au hasard parcourraient sinon la liste des comptes à volonté.
  await limit(d.store, `delreqip:${await sha256Hex(clientIp(req))}`, 10, 3600);
  await limit(d.store, `delreq:${await sha256Hex(email)}`, 3, 86_400);
  // Réponse identique que le compte existe ou non (pas d'énumération des comptes).
  const userId = await d.store.userIdByEmail(email);
  if (userId) {
    const en = isEnglish(await d.store.userSettings(userId));
    const token = randomToken();
    await d.store.createDeletionRequest(email, await sha256Hex(token), new Date(d.now() + 24 * 3600_000).toISOString());
    await d.email.send({
      to: email,
      subject: en ? "SignalTrack: confirm the deletion of your account" : "SignalTrack : confirmer la suppression de votre compte",
      text: en
        ? `To permanently delete your account, open this link within 24 hours:\n${d.config.publicSiteUrl}/delete-account?token=${token}\n\nIf you did not ask for this, ignore this e-mail.`
        : `Pour supprimer définitivement votre compte, ouvrez ce lien sous 24 heures :\n${d.config.publicSiteUrl}/delete-account?token=${token}\n\nSi vous n'êtes pas à l'origine de cette demande, ignorez cet e-mail.`,
    });
  }
  return json(202, { status: "check_your_email" });
}

export async function confirmDeletion(token: string, d: Deps): Promise<boolean> {
  if (!/^[A-Za-z0-9_-]{20,100}$/.test(token)) return false;
  const email = await d.store.consumeDeletionRequest(await sha256Hex(token));
  if (!email) return false;
  const userId = await d.store.userIdByEmail(email);
  if (userId) await deleteAccount(userId, d);
  return true;
}
