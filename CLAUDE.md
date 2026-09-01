# Project: 1v1 Competitive Coding Platform

Building a microservices platform where two players duel on a coding
problem in real time. The duel is the product; everything else is
plumbing that should be bought rather than built where possible.

## Goal
Ship a real product people can play on. Depth where it differentiates,
off-the-shelf everywhere else.

## Stack
Java 21, Spring Boot 3, Spring Cloud Gateway, Postgres, Redis, Docker,
Terraform. Frontend: Next.js + Tailwind, shipped as a static export.
AWS: two EC2 boxes, one for the app and one for Judge0. Fargate was
considered and rejected -- see PLAN.md; it costs ~$100/mo more for no
benefit at this scale, and Judge0 needs a kernel setting a managed
container runtime will not give you.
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
6. AWS deploy (incl. Judge0 on EC2) + Terraform + CI/CD  -- DONE, applied
7. Harden — HTTPS, backups, load test, Redis duel state, queue if
   measured, chaos test, security doc  -- IN PROGRESS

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

STEPS 1-5 DONE. Judge0 judging, 109 CodeContests problems (rating 800-1200,
1,870 hidden tests) loaded into Postgres, judge-service returning real verdicts
for Python/Java/C++, duel-service running WebSocket matchmaking with live
opponent progress and first-correct-wins, user-service doing BCrypt + JWT + Elo,
and a gateway as the single front door.

The compile-per-test slowness is FIXED. WrappedRunner sends one Judge0
submission carrying the player's code plus every input; it compiles once and
runs their program per input. Python 21 tests 5.7s -> 0.6s, C++ 27 tests
16.8s -> 1.7s, Java 27 tests ~37s -> 4.5s. No language restriction needed.

STEP 6 DONE AND APPLIED (2026-09-01). The stack is live on AWS.

    site        http://16.171.123.232      (Elastic IP, fixed)
    judge0      http://10.0.1.136:2358     (private only; its PUBLIC ip is
                                            dynamic and has already changed once)
    registry    283923228394.dkr.ecr.eu-north-1.amazonaws.com/versus/<service>
    region      eu-north-1, ~$35/month against $200 of credits

24 Terraform resources: VPC, subnet, internet gateway, routing, two security
groups, an SSH key pair, 5 ECR repositories with cleanup policies, an IAM role
for image pulls, two t3.small instances and an Elastic IP. The old hand-built
judge box (16.171.175.7) has been terminated; no orphaned volumes or addresses.

Verified on the live box: register, login, /users/me, 109 problems served,
a full guest-vs-guest duel matched over WebSocket with a real Judge0 verdict,
/internal/** returning 404 from outside, and Judge0 unreachable from the
internet.

FRONTEND DONE. web/ is a Next.js 16 + Tailwind 4 app: a landing page, sign in,
and the duel screen, with CodeMirror 6 as the editor. Design is white + frosted
glass in Poppins/Montserrat -- the blur is not decoration, it marks the opponent
panel, whose progress you can read and whose code you never can. See
web/DESIGN.md. It ships as a STATIC EXPORT behind nginx (about 10 MB, versus a
Node server the 2 GB box cannot spare) and is served from the gateway's own
origin, so every API call is relative and there is no CORS or build-time URL to
keep in step.

TESTS EXIST, BARELY. 14 of them: EloTest (8) and TokenServiceTest (6). Both are
pure logic, no database. Everything else is still verified by hand.

NEXT: step 7 -- harden. In priority order:
  1. HTTPS. Needs a domain (~$10/yr), then Caddy. Until then passwords cross
     the wire in plain text and NO REAL ACCOUNTS should be created.
  2. Backups. Postgres is a Docker volume on one instance with no snapshot.
     pg_dump to S3 is about an hour of work.
  3. Load test (k6). The ceiling is estimated at ~20 concurrent duels from
     component timings, never measured. The judge box runs 2 workers on 2 vCPU,
     so exactly 2 submissions are judged at once -- that is the binding limit.
  4. Move duel state (queue + live duels) from duel-service memory into Redis.
     Until then a second app instance would keep its own queue and matchmaking
     would silently break, so horizontal scaling is impossible.
  5. Alerting, the unenforced duel timer, chaos test, security doc.

Operational notes worth keeping:
  - SSH is locked to operator_cidr. Subhajit's IP changes often (twice in one
    day). When SSH stops working:
    terraform apply -var="operator_cidr=$(curl -s https://checkip.amazonaws.com)/32"
  - terraform.tfstate is gitignored and exists ONLY on the laptop. Losing it
    means Terraform forgets it owns these servers.
  - terraform destroy / apply is the cheap way to run this: ~$35/month becomes
    roughly $4 if the boxes only run while being worked on.
  - Test accounts on the live database: smoketest01, guest-liveA, guest-liveB.
