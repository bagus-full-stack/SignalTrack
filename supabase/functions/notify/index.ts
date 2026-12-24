// Interne : appelée par le déclencheur de sentinel_event (pg_net) et chaque minute pour le repli e-mail.
import { route } from "../_signaltrack_shared/http.ts";
import { notify } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";

Deno.serve(route(["POST"], (req) => notify(req, deps())));
