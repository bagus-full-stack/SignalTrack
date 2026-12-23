// Assemble les dépendances à partir des secrets du serveur (jamais dans le dépôt).
import type { Deps } from "./handlers.ts";
import { SupabaseStore } from "./supabase_store.ts";
import { ApnsClient, FcmClient, PlatformPushSender } from "./push.ts";
import { BrevoEmailSender, DisabledEmailSender, type EmailSender, ScalewayEmailSender } from "./email.ts";

const env = (k: string) => Deno.env.get(k) ?? "";

let cached: Deps | null = null;

export function deps(): Deps {
  if (cached) return cached;
  const fcmJson = env("FCM_SERVICE_ACCOUNT_JSON");
  const apnsKey = env("APNS_PRIVATE_KEY");
  const from = { email: env("EMAIL_FROM") || "alertes@signaltrack.app", name: "SignalTrack" };
  let email: EmailSender = new DisabledEmailSender();
  if (env("SCW_SECRET_KEY")) email = new ScalewayEmailSender(env("SCW_SECRET_KEY"), env("SCW_PROJECT_ID"), from);
  else if (env("BREVO_API_KEY")) email = new BrevoEmailSender(env("BREVO_API_KEY"), from);

  cached = {
    store: new SupabaseStore(env("SUPABASE_URL"), env("SUPABASE_SERVICE_ROLE_KEY")),
    push: new PlatformPushSender(
      fcmJson ? new FcmClient(JSON.parse(fcmJson)) : null,
      apnsKey ? new ApnsClient({
        teamId: env("APPLE_TEAM_ID"),
        keyId: env("APNS_KEY_ID"),
        privateKey: apnsKey,
        bundleId: env("IOS_BUNDLE_ID") || "dev.assami.signaltrack",
        production: env("APNS_PRODUCTION") === "true",
      }) : null,
    ),
    email,
    config: {
      notifySecret: env("NOTIFY_SECRET"),
      tokenEncryptionKey: env("TOKEN_ENCRYPTION_KEY") || null,
      publicSiteUrl: env("PUBLIC_SITE_URL") || "https://signaltrack.app",
      apple: env("SIWA_PRIVATE_KEY") ? {
        teamId: env("APPLE_TEAM_ID"),
        keyId: env("SIWA_KEY_ID"),
        clientId: env("SIWA_CLIENT_ID") || env("IOS_BUNDLE_ID") || "dev.assami.signaltrack",
        privateKey: env("SIWA_PRIVATE_KEY"),
      } : null,
      google: null,
      fallbackAfterSeconds: Number(env("FALLBACK_AFTER_SECONDS") || 120),
    },
    fetch,
    now: () => Date.now(),
  };
  return cached;
}
