// Point de test léger pour le diagnostic réseau : aucune donnée, aucune journalisation de contenu.
import { route } from "../_shared/http.ts";
import { ping } from "../_shared/handlers.ts";
import { deps } from "../_shared/env.ts";

Deno.serve(route(["GET", "HEAD"], (req) => ping(req, deps())));
