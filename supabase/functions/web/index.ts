// Site public minimal servi par une fonction (derrière un nom de domaine dédié, ex. signaltrack.app).
import { errorResponse, json } from "../_signaltrack_shared/http.ts";
import { confirmDeletion, deletionRequest } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";
import { deletionConfirm, deletionForm, licenses, privacy, terms } from "./pages.ts";

Deno.serve(async (req) => {
  const url = new URL(req.url);
  const path = url.pathname.replace(/^\/web/, "").replace(/\/$/, "") || "/privacy";
  try {
    if (req.method === "GET" && path === "/privacy") return privacy();
    if (req.method === "GET" && path === "/terms") return terms();
    if (req.method === "GET" && path === "/licenses") return licenses();
    if (path === "/delete-account") {
      if (req.method === "POST") {
        const body = await req.clone().json().catch(() => ({}));
        // La confirmation exige un clic (POST) : un lien ouvert par un antivirus de messagerie ne supprime rien.
        if (typeof body?.token === "string") {
          const ok = await confirmDeletion(body.token, deps());
          return json(ok ? 200 : 410, { status: ok ? "deleted" : "invalid_or_expired" });
        }
        return await deletionRequest(req, deps());
      }
      const token = url.searchParams.get("token");
      if (req.method === "GET" && token) return deletionConfirm(token);
      if (req.method === "GET") return deletionForm();
    }
    return json(404, { error: { code: "not_found", message: "Page introuvable" } });
  } catch (e) {
    return errorResponse(e);
  }
});
