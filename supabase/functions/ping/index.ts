// Point de test léger pour le diagnostic réseau : aucune donnée, aucune journalisation de contenu.
import { route } from "../_signaltrack_shared/http.ts";
import { ping } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";

Deno.serve(route(["GET", "HEAD"], (req) => ping(req, deps())));
