import { route } from "../_shared/http.ts";
import { accountDelete } from "../_shared/handlers.ts";
import { deps } from "../_shared/env.ts";

Deno.serve(route(["POST"], (req) => accountDelete(req, deps())));
