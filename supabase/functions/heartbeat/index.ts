import { route } from "../_shared/http.ts";
import { heartbeat } from "../_shared/handlers.ts";
import { deps } from "../_shared/env.ts";

Deno.serve(route(["POST"], (req) => heartbeat(req, deps())));
