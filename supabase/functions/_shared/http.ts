// Outils HTTP communs : format d'erreur unique, validation, enveloppe de gestionnaire.

export class HttpError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

export function json(status: number, body: unknown, headers: Record<string, string> = {}): Response {
  return new Response(body === null ? null : JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...headers },
  });
}

export const noContent = () => new Response(null, { status: 204, headers: { "Cache-Control": "no-store" } });

export function errorResponse(e: unknown): Response {
  if (e instanceof HttpError) return json(e.status, { error: { code: e.code, message: e.message } });
  // Aucun détail interne ni donnée personnelle dans la réponse ou les journaux (S-07, S-14).
  console.error("internal_error", e instanceof Error ? e.name : typeof e);
  return json(500, { error: { code: "internal_error", message: "Erreur interne" } });
}

export async function readJson(req: Request, maxBytes = 16_384): Promise<Record<string, unknown>> {
  const text = await req.text();
  if (text.length > maxBytes) throw new HttpError(413, "payload_too_large", "Requête trop volumineuse");
  if (!text) return {};
  try {
    const v = JSON.parse(text);
    if (typeof v !== "object" || v === null || Array.isArray(v)) throw new Error();
    return v as Record<string, unknown>;
  } catch {
    throw new HttpError(400, "invalid_payload", "JSON invalide");
  }
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export const v = {
  uuid(body: Record<string, unknown>, key: string, optional = false): string | undefined {
    const value = body[key];
    if (value === undefined || value === null) {
      if (optional) return undefined;
      throw new HttpError(400, "invalid_payload", `Champ manquant : ${key}`);
    }
    if (typeof value !== "string" || !UUID.test(value)) throw new HttpError(400, "invalid_payload", `UUID invalide : ${key}`);
    return value.toLowerCase();
  },
  string(body: Record<string, unknown>, key: string, opts: { min?: number; max?: number; optional?: boolean } = {}): string | undefined {
    const value = body[key];
    if (value === undefined || value === null) {
      if (opts.optional) return undefined;
      throw new HttpError(400, "invalid_payload", `Champ manquant : ${key}`);
    }
    if (typeof value !== "string") throw new HttpError(400, "invalid_payload", `Texte attendu : ${key}`);
    if (value.length < (opts.min ?? 0) || value.length > (opts.max ?? 1000)) {
      throw new HttpError(400, "invalid_payload", `Longueur invalide : ${key}`);
    }
    return value;
  },
  int(body: Record<string, unknown>, key: string, min: number, max: number, optional = false): number | undefined {
    const value = body[key];
    if (value === undefined || value === null) {
      if (optional) return undefined;
      throw new HttpError(400, "invalid_payload", `Champ manquant : ${key}`);
    }
    if (typeof value !== "number" || !Number.isInteger(value) || value < min || value > max) {
      throw new HttpError(400, "invalid_payload", `Entier hors limites : ${key}`);
    }
    return value;
  },
  oneOf<T extends string>(body: Record<string, unknown>, key: string, values: readonly T[]): T {
    const value = body[key];
    if (typeof value !== "string" || !values.includes(value as T)) {
      throw new HttpError(400, "invalid_payload", `Valeur invalide : ${key}`);
    }
    return value as T;
  },
  isoDate(body: Record<string, unknown>, key: string): string {
    const value = body[key];
    if (typeof value !== "string" || Number.isNaN(Date.parse(value))) {
      throw new HttpError(400, "invalid_payload", `Date ISO invalide : ${key}`);
    }
    return new Date(value).toISOString();
  },
};

export function bearer(req: Request): string {
  const header = req.headers.get("Authorization") ?? "";
  const m = header.match(/^Bearer\s+(.+)$/i);
  if (!m) throw new HttpError(401, "unauthorized", "Authentification requise");
  return m[1];
}

export type Handler = (req: Request) => Promise<Response>;

/** Enveloppe : méthodes autorisées et conversion des erreurs. */
export function route(methods: string[], handler: Handler): Handler {
  return async (req) => {
    if (!methods.includes(req.method)) return json(405, { error: { code: "method_not_allowed", message: "Méthode non autorisée" } });
    try {
      return await handler(req);
    } catch (e) {
      return errorResponse(e);
    }
  };
}
