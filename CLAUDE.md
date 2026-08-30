# Project: 1v1 Competitive Coding Platform

Building a microservices platform where two players duel on a coding
problem in real time. The duel is the product; everything else is
plumbing that should be bought rather than built where possible.

## Goal
Ship a real product people can play on. Depth where it differentiates,
off-the-shelf everywhere else.

## Stack
Java 21, Spring Boot 3, Spring Cloud Gateway, Postgres, Redis, Docker,
AWS (ECS Fargate + EC2 for Judge0), Terraform.
Code execution: self-hosted Judge0. We do not write our own judge.

## Build order (do not skip ahead)
See PLAN.md for full detail, verified facts, and the open decisions.

1. Judge0 reachable (hosted API or own EC2 — NOT this Mac, see PLAN.md)
   + thin Java client that submits source and returns a verdict
2. Problem service — problems + test cases as folders in the repo,
   loaded into Postgres
3. Submission API — REST, synchronous against Judge0, verdict persisted.
   No queue yet; add it when load justifies it
4. Duel service — WebSockets, match state machine, matchmaking. THE PRODUCT
5. Supporting services — auth, rating, gateway
6. AWS deploy (incl. Judge0 on EC2) + Terraform + CI/CD
7. Harden — queue, load test, chaos test, security doc, design doc

## HOW I WANT YOU TO WORK WITH ME — IMPORTANT
I am learning this, not shipping it. Follow these strictly:

- ONE step at a time. One file or one concept per response. Then STOP
  and wait for me to run it and report back.
- NEVER generate multiple files in a single response.
- Before writing any code, explain in plain English what we are about to
  build and why it is needed. Then write it.
- After every code block, explain what each non-obvious line does.
- End every response by telling me exactly what command to run and what
  output I should expect.
- If I paste an error, explain the cause before giving the fix.
- Do not add features I did not ask for. Do not refactor unprompted.
- When there is a real design decision, present the options and the
  tradeoff, and let me choose. Do not silently pick one.
- Before building any component, tell me whether an existing tool already
  does it and whether we should use that instead. Ask this BEFORE writing
  code, even if the build order above says to build it.
- Ask me a comprehension question when I finish a tricky step.

## Current status
Judge0 is LIVE on EC2 (see judge0/SERVER.md). A custom Docker sandbox was built and then deleted once
we decided to use Judge0 instead. Judge0 was proven NOT to run on this Mac
(needs cgroup v1, Docker Desktop is v2) — it must live on a Linux server.
Its config files are ready in judge0/.

STEP 1 DONE. Judge0 runs on EC2; judge0-client/ is a working Java client
(Judge0Client.run() -> Verdict) verified against Python, Java and C++.

STEPS 2 AND 3 DONE. 109 CodeContests problems (rating 800-1200, 1,870 hidden tests)
in problems/, loaded into Postgres by judge-service on startup. judge-service exposes
GET /api/problems + POST /api/submissions and returns real verdicts for Python, Java
and C++. Local Postgres on :5433, Redis on :6380 (5432 is taken by another project).

The compile-per-test slowness is FIXED. WrappedRunner sends one Judge0 submission
carrying the player's code plus every input; it compiles once and runs their program per
input as a subprocess. Python 21 tests 5.7s -> 0.6s, C++ 27 tests 16.8s -> 1.7s, Java 27
tests ~37s -> 4.5s. All three languages usable at launch; no restriction needed.

STEP 4 DONE. duel-service (port 8082) has WebSocket matchmaking, live opponent progress,
first-correct-wins, forfeit on disconnect, and a playable UI at http://localhost:8082.
Owns the `duel` Postgres schema; judge-service owns `public`.

STEP 5 DONE. user-service (:8083) does register/login with BCrypt + JWT and Elo ratings;
versus-auth is the shared token library; gateway (:8080) is the single front door.
duel-service now takes identity from the token, guests play unrated. Attribution is in
the UI. Everything is reachable through http://localhost:8080.

STEP 6 BUILT (not applied). deploy/ has a Dockerfile, production compose, Terraform for
two EC2 boxes + ECR + networking, bootstrap and deploy scripts, and GitHub Actions.
Rate limiting and configurable CORS are in; SecretGuard makes prod refuse to boot on a
placeholder secret. The whole stack was verified running in containers locally --
register, login, a rated duel, and 429 on rate-limit breach.

`terraform apply` has NOT been run: it costs money and creates public infrastructure,
so that is Subhajit's call. See deploy/README.md.

NEXT: step 7 -- harden. Also still missing: HTTPS (needs a domain), backups, alerting,
and any automated tests at all.