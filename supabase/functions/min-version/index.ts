import { route } from "../_shared/http.ts";
import { minVersion } from "../_shared/handlers.ts";
import { deps } from "../_shared/env.ts";

Deno.serve(route(["GET"], (req) => minVersion(req, deps())));
