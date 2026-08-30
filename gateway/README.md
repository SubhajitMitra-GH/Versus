# gateway

The single front door. Port 8080 — the only one a browser needs to know.

    /api/auth/**, /api/users/**            -> user-service   :8083
    /api/problems/**, /api/submissions/**  -> judge-service  :8081
    /ws/**                                 -> duel-service   :8082  (WebSocket upgrade)
    /**                                    -> duel-service   :8082  (duel API + the UI)

Order matters: the first matching route wins, so the catch-all is last.

## Why it exists

Without it the browser has to know that accounts are on 8083, problems on 8081 and duels
on 8082 — three origins, three sets of CORS rules, and three things to change whenever
anything moves. With it, everything is one address and this routing table is the only
place that knows where each service really is.

It is also the natural home for anything that should apply to every request regardless of
which service answers: rate limiting, TLS termination, request logging. **None of those
are configured yet.**

## Note

`/internal/**` is deliberately NOT routed. Service-to-service endpoints must not be
reachable from the public front door — a player should never be able to move their own
rating by calling the internal API directly.
