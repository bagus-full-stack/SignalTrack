// Échange le code d'autorisation Sign in with Apple contre un refresh token chiffré (révocation à la suppression).
import { route } from "../_signaltrack_shared/http.ts";
import { appleToken } from "../_signaltrack_shared/handlers.ts";
import { deps } from "../_signaltrack_shared/env.ts";

Deno.serve(route(["POST"], (req) => appleToken(req, deps())));
