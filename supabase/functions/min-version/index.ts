import { route } from "../_signaltrack_shared/http.ts";
import { minVersion } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";

Deno.serve(route(["GET"], (req) => minVersion(req, deps())));
