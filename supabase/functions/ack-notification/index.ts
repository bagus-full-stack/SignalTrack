import { route } from "../_signaltrack_shared/http.ts";
import { ackNotification } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";

Deno.serve(route(["POST"], (req) => ackNotification(req, deps())));
