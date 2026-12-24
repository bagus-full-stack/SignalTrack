// Tests des clients APNs et FCM avec un serveur simulé : signature ES256 vérifiée, cache des jetons.
import { assert, assertEquals } from "./assert.ts";
import { ApnsClient, FcmClient } from "../_signaltrack_shared/push.ts";
import { b64urlDecode } from "../_signaltrack_shared/crypto.ts";

async function pem(key: CryptoKey): Promise<string> {
  const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", key));
  const b64 = btoa(String.fromCharCode(...der)).match(/.{1,64}/g)!.join("\n");
  return `-----BEGIN PRIVATE KEY-----\n${b64}\n-----END PRIVATE KEY-----`;
}

Deno.test("APNs : JWT ES256 valide, en-têtes corrects, jeton mis en cache 50 min", async () => {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  const calls: { url: string; headers: Headers; body: string }[] = [];
  let now = 1_800_000_000_000;
  const client = new ApnsClient(
    { teamId: "TEAM123456", keyId: "KEY1234567", privateKey: await pem(pair.privateKey), bundleId: "dev.assami.signaltrack", production: false },
    (async (url: string | URL | Request, init?: RequestInit) => {
      calls.push({ url: String(url), headers: new Headers(init?.headers), body: String(init?.body) });
      return new Response(null, { status: 200 });
    }) as typeof fetch,
    () => now,
  );
  const result = await client.send("abcdef0123", { title: "T", body: "B", data: { type: "lost" } });
  assert(result.ok);
  const call = calls[0];
  assertEquals(call.url, "https://api.sandbox.push.apple.com/3/device/abcdef0123");
  assertEquals(call.headers.get("apns-topic"), "dev.assami.signaltrack");
  assertEquals(call.headers.get("apns-push-type"), "alert");
  const jwt = call.headers.get("authorization")!.replace("bearer ", "");
  const [h, p, s] = jwt.split(".");
  assertEquals(JSON.parse(new TextDecoder().decode(b64urlDecode(h))), { alg: "ES256", kid: "KEY1234567" });
  assertEquals(JSON.parse(new TextDecoder().decode(b64urlDecode(p))).iss, "TEAM123456");
  const valid = await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, pair.publicKey, b64urlDecode(s), new TextEncoder().encode(`${h}.${p}`));
  assert(valid, "signature vérifiable avec la clé publique");
  assertEquals(JSON.parse(call.body).aps["mutable-content"], 1);

  now += 30 * 60_000;
  await client.send("abcdef0123", { title: "T", body: "B", data: {} });
  assertEquals(calls[1].headers.get("authorization"), calls[0].headers.get("authorization"), "jeton réutilisé avant 50 min");
  now += 25 * 60_000;
  await client.send("abcdef0123", { title: "T", body: "B", data: {} });
  assert(calls[2].headers.get("authorization") !== calls[0].headers.get("authorization"), "jeton renouvelé après 50 min");
});

Deno.test("APNs : 410 signale un jeton invalide", async () => {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign"]);
  const client = new ApnsClient(
    { teamId: "T", keyId: "K", privateKey: await pem(pair.privateKey), bundleId: "b", production: true },
    (async () => new Response(JSON.stringify({ reason: "Unregistered" }), { status: 410 })) as typeof fetch,
  );
  const r = await client.send("tok", { title: "", body: "", data: {} });
  assertEquals(r.ok, false);
  if (!r.ok) assertEquals(r.invalidToken, true);
});

Deno.test("FCM : jeton OAuth obtenu une fois, message de données haute priorité", async () => {
  const pair = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign"]);
  const calls: { url: string; body: string }[] = [];
  const client = new FcmClient(
    { project_id: "signaltrack-test", client_email: "push@signaltrack-test.iam.gserviceaccount.com", private_key: await pem(pair.privateKey) },
    (async (url: string | URL | Request, init?: RequestInit) => {
      calls.push({ url: String(url), body: String(init?.body) });
      if (String(url).includes("oauth2")) return new Response(JSON.stringify({ access_token: "ya29.test", expires_in: 3600 }));
      return new Response("{}", { status: 200 });
    }) as typeof fetch,
  );
  await client.send("fcm-token", { title: "Titre", body: "Corps", data: { type: "lost" } });
  await client.send("fcm-token", { title: "Titre", body: "Corps", data: { type: "lost" } });
  assertEquals(calls.filter((c) => c.url.includes("oauth2")).length, 1);
  const message = JSON.parse(calls[1].body).message;
  assertEquals(message.android.priority, "HIGH");
  assertEquals(message.data.title, "Titre");
  assertEquals(calls[1].url, "https://fcm.googleapis.com/v1/projects/signaltrack-test/messages:send");
});
