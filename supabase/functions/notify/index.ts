// Interne : appelée par le déclencheur de sentinel_event (pg_net) et chaque minute pour le repli e-mail.
import { route } from "../_shared/http.ts";
import { notify } from "../_shared/handlers.ts";
import { deps } from "../_shared/env.ts";

Deno.serve(route(["POST"], (req) => notify(req, deps())));
