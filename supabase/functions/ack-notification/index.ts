import { route } from "../_shared/http.ts";
import { ackNotification } from "../_shared/handlers.ts";
import { deps } from "../_shared/env.ts";

Deno.serve(route(["POST"], (req) => ackNotification(req, deps())));
