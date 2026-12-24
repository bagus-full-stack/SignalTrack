// POST /share-link : crée un lien ; DELETE /share-link/{id} : le révoque.
import { HttpError, route } from "../_signaltrack_shared/http.ts";
import { createShareLink, revokeShareLink } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";

Deno.serve(route(["POST", "DELETE"], (req) => {
  if (req.method === "POST") return createShareLink(req, deps());
  const id = new URL(req.url).pathname.split("/").filter(Boolean).pop() ?? "";
  if (!/^[0-9a-f-]{36}$/i.test(id)) throw new HttpError(404, "link_not_found", "Lien inconnu");
  return revokeShareLink(req, deps(), id.toLowerCase());
}));
