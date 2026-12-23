// Notifications push : FCM HTTP v1 pour Android, APNs en direct pour iOS (décision de cadrage).
import { importEcPrivateKey, importRsaPrivateKey, signJwt } from "./crypto.ts";

export interface PushMessage {
  title: string;
  body: string;
  data: Record<string, string>;
}

export type PushResult = { ok: true } | { ok: false; error: string; invalidToken: boolean };

export interface PushSender {
  send(platform: "android" | "ios", token: string, message: PushMessage): Promise<PushResult>;
}

type Fetch = typeof fetch;

export interface ApnsConfig {
  teamId: string;
  keyId: string;
  /** Contenu du fichier .p8 (clé d'authentification APNs). */
  privateKey: string;
  bundleId: string;
  production: boolean;
}

/** Client APNs par jeton : JWT ES256 renouvelé toutes les 50 minutes (Apple : entre 20 et 60 min). */
export class ApnsClient {
  private cached?: { token: string; issuedAt: number };

  constructor(private config: ApnsConfig, private fetchFn: Fetch = fetch, private now = () => Date.now()) {}

  async providerToken(): Promise<string> {
    const issued = this.cached?.issuedAt ?? 0;
    if (this.cached && this.now() - issued < 50 * 60_000) return this.cached.token;
    const key = await importEcPrivateKey(this.config.privateKey);
    const iat = Math.floor(this.now() / 1000);
    const token = await signJwt({ alg: "ES256", kid: this.config.keyId }, { iss: this.config.teamId, iat }, key);
    this.cached = { token, issuedAt: this.now() };
    return token;
  }

  async send(deviceToken: string, message: PushMessage): Promise<PushResult> {
    const host = this.config.production ? "https://api.push.apple.com" : "https://api.sandbox.push.apple.com";
    const res = await this.fetchFn(`${host}/3/device/${deviceToken}`, {
      method: "POST",
      headers: {
        authorization: `bearer ${await this.providerToken()}`,
        "apns-topic": this.config.bundleId,
        "apns-push-type": "alert",
        "apns-priority": "10",
        "apns-expiration": String(Math.floor(this.now() / 1000) + 3600),
        "content-type": "application/json",
      },
      body: JSON.stringify({
        aps: {
          alert: { title: message.title, body: message.body },
          sound: "default",
          // Bouton « Vu » sur iPhone (F-SEN-10).
          category: "ALERT",
          "interruption-level": "time-sensitive",
          // Permet à l'extension de service de confirmer la réception (F-SEN-12).
          "mutable-content": 1,
        },
        ...message.data,
      }),
    });
    if (res.ok) return { ok: true };
    const reason = await res.json().then((b) => String(b?.reason ?? res.status)).catch(() => String(res.status));
    // 410 : jeton retiré ; BadDeviceToken / Unregistered : jeton invalide.
    const invalid = res.status === 410 || reason === "BadDeviceToken" || reason === "Unregistered";
    return { ok: false, error: `apns:${reason}`, invalidToken: invalid };
  }
}

export interface FcmServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

/** Client FCM HTTP v1 : jeton OAuth2 obtenu par un JWT RS256 du compte de service. */
export class FcmClient {
  private cached?: { token: string; expiresAt: number };

  constructor(private account: FcmServiceAccount, private fetchFn: Fetch = fetch, private now = () => Date.now()) {}

  async accessToken(): Promise<string> {
    if (this.cached && this.cached.expiresAt - 60_000 > this.now()) return this.cached.token;
    const iat = Math.floor(this.now() / 1000);
    const assertion = await signJwt(
      { alg: "RS256", typ: "JWT" },
      {
        iss: this.account.client_email,
        scope: "https://www.googleapis.com/auth/firebase.messaging",
        aud: "https://oauth2.googleapis.com/token",
        iat,
        exp: iat + 3600,
      },
      await importRsaPrivateKey(this.account.private_key),
    );
    const res = await this.fetchFn("https://oauth2.googleapis.com/token", {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
    });
    if (!res.ok) throw new Error(`fcm_oauth_${res.status}`);
    const body = await res.json();
    this.cached = { token: body.access_token, expiresAt: this.now() + (body.expires_in ?? 3600) * 1000 };
    return this.cached.token;
  }

  async send(deviceToken: string, message: PushMessage): Promise<PushResult> {
    const res = await this.fetchFn(`https://fcm.googleapis.com/v1/projects/${this.account.project_id}/messages:send`, {
      method: "POST",
      headers: { authorization: `Bearer ${await this.accessToken()}`, "content-type": "application/json" },
      body: JSON.stringify({
        message: {
          token: deviceToken,
          // Message de données : l'application affiche la notification et confirme sa réception.
          data: { ...message.data, title: message.title, body: message.body },
          android: { priority: "HIGH", ttl: "3600s" },
        },
      }),
    });
    if (res.ok) return { ok: true };
    const body = await res.json().catch(() => ({}));
    const status = String(body?.error?.status ?? res.status);
    const invalid = res.status === 404 || status === "NOT_FOUND" || status === "UNREGISTERED" ||
      JSON.stringify(body).includes("UNREGISTERED");
    return { ok: false, error: `fcm:${status}`, invalidToken: invalid };
  }
}

export class PlatformPushSender implements PushSender {
  constructor(private fcm: FcmClient | null, private apns: ApnsClient | null) {}

  send(platform: "android" | "ios", token: string, message: PushMessage): Promise<PushResult> {
    if (platform === "android") {
      return this.fcm ? this.fcm.send(token, message) : Promise.resolve({ ok: false, error: "fcm:not_configured", invalidToken: false });
    }
    return this.apns ? this.apns.send(token, message) : Promise.resolve({ ok: false, error: "apns:not_configured", invalidToken: false });
  }
}
