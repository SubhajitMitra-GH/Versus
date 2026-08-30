# duel-service

The product. Two players get the same problem; first correct answer wins.

## Play it

    docker compose up -d
    java -jar judge-service/target/judge-service.jar   # port 8081
    java -jar duel-service/target/duel-service.jar     # port 8082

Open **http://localhost:8082** in two browser tabs, give each a different name, hit
*Find opponent* in both. You are duelling yourself.

## How a duel runs

    player                        duel-service                  judge-service
      |  ws connect ?player=alice      |                              |
      |  JOIN ------------------------>|  (queue; pair when 2 waiting)|
      |                                |  GET /api/problems/random -->|
      |<----------------- MATCH_FOUND  |  (same problem to both)      |
      |  SUBMIT ---------------------->|  POST /api/submissions ----->|
      |<----------------- JUDGING      |                              |
      |<----------------- RESULT       |<-------------- verdict       |
      |     opponent gets OPPONENT_PROGRESS (verdict + tests passed,  |
      |     never their code)                                         |
      |<----------------- MATCH_OVER   |  first ACCEPTED wins         |

## Messages

Client sends `{"type":"JOIN"}` and
`{"type":"SUBMIT","language":"PYTHON","sourceCode":"..."}`.

Server sends `CONNECTED`, `QUEUED`, `MATCH_FOUND`, `JUDGING`, `RESULT`,
`OPPONENT_PROGRESS`, `MATCH_OVER`, `ERROR`.

## Design notes

**Why a WebSocket.** "Your opponent just passed 12 of 21 tests" arrives with no request
behind it. Only the server knows when it happened. That push is what makes this a game
rather than a form.

**Why the opponent sees progress but not code.** Watching someone close in on you is the
whole tension of the format. Showing their source would just be cheating.

**Why match state is in memory.** A duel lives for minutes and every transition is pushed
to two live sockets; persisting each step would add database latency to the one thing that
must feel immediate. Postgres records the outcome and every attempt, which is what history
and ratings need. The cost: duels do not survive a restart, and a second instance would
not share the first one's queue. Both are fixed with Redis at step 6 — it is already in
the compose file.

**Why judging runs on its own thread pool.** Judging takes 0.6–5s. On the socket thread it
would freeze that player's connection, including the message telling them they just lost.

**Why `Duel.finish` is synchronized.** Two correct submissions milliseconds apart on
different threads would otherwise both be told they won.

**Why its own database schema.** judge-service owns `public`, this owns `duel`. The
boundary is enforced by the database, not by good intentions. It also fixed a real bug:
sharing a schema made Flyway see the other service's tables, assume the database was
already at version 1, and silently skip this service's migration.

## Not done yet

- **No auth.** Identity is `?player=name` in the URL — anyone can claim any name. Step 5.
- **No rating.** Duels are recorded but nothing computes skill from them. Step 5.
- **No timer in the UI**, and `max-duration-minutes` is configured but not enforced —
  a duel where nobody submits stays open until someone disconnects.
- **CORS is wide open** (`setAllowedOriginPatterns("*")`) for local development. Must be
  restricted before this is exposed publicly.
- **Only one problem per duel**, chosen at random from the 800–1000 rating band.
