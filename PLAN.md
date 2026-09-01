# Versus — Build Plan

A 1v1 coding duel platform. Two players get the same problem.
First correct solution wins.

Written 2026-08-27.

---

## The one-line summary

We build the game. We rent the code runner.

---

## What we are NOT building (and why)

| Thing | Why not |
|---|---|
| A compiler or interpreter | Judge0 ships 47 of them. Nobody writes these. |
| A code sandbox | We built one, then deleted it. Judge0 does it better. NeetCode uses Judge0 too — his `judge0-custom-helper` repo on GitHub proves it. |
| LeetCode's questions | Their test cases are secret. No API, no download. Door is closed. |
| A queue (Kafka/SQS) | Solves a load problem we do not have yet. Add at step 7 if measured. |

## What we ARE building

The duel. Matchmaking, live opponent progress, the state machine,
who won, ratings. This is the product. Everything else is setup.

---

## Known facts (verified, not guessed)

**Judge0**
- 47 languages incl. Python 3.8 (id 71), Java 13 (id 62), C++ GCC 9.2 (id 54), Node 12 (id 63)
- Versions are old (2019-era). Fixable later by building a custom image — this is
  exactly what NeetCode's `judge0-custom-helper` does.
- **Does NOT run on this Mac.** Proven, not assumed: its sandbox (`isolate`) needs
  cgroup v1; Docker Desktop's Linux VM is cgroup v2. Error was
  `Failed to create control group /sys/fs/cgroup/memory/box-0/`.
  Also amd64-only, no arm64 image. Not fixable from a config file.
  => Judge0 must live on a Linux server. This is normal. Nobody runs it locally.
- Config files already prepared in `judge0/` (compose file + conf with generated
  passwords). These are what get copied to the server. `judge0.conf` is gitignored.

**CodeContests dataset** (the free problem source, if we use it)
- ~4,044 problems, CC BY 4.0 (free, just credit them)
- Has difficulty: `EASY`/`MEDIUM`/`HARD` labels AND a numeric rating 800-3500
- Has test cases, pre-split into public (shown) and private (hidden)
- Has time + memory limits
- Tags are `greedy`, `math`, `dp`, `graphs` — NOT `Arrays`/`Strings`/`LinkedList`
- Sourced from Codeforces/AtCoder/CodeChef => contest-style story problems,
  players parse their own input. Filtered to rating <= 1200 gives 5-15 min duels.

---

## DECIDED — hosting

- **AWS EC2**, one server. Subhajit has no AWS account yet => qualifies for the
  new-account offer: **$200 credits, 6 months**. A t3.small (2 vCPU, 2 GB) is
  ~$15/mo, so ~$90 of the $200 covers the whole 6 months.
- Rejected: Oracle always-free (1/8th of a CPU core — Java/C++ compiles crawl,
  and burst-throttling makes execution times inconsistent, which is fatal for a
  judge that must report fair timings). Rejected Cloudflare R2 (object storage,
  cannot execute code).
- **Revised at step 6: TWO boxes, not one.** ~$35/mo total.
  The original plan was one box running everything. Building it changed the
  answer, for two reasons:
  - **Security.** The judge box runs code written by strangers, and Judge0 has
    had sandbox-escape bugs. Keeping it away from the database, the password
    hashes and the token signing key means a compromise there steals nothing.
    Judge0's port accepts connections only from the app box's security group,
    and the judge box carries no IAM role, so there are no AWS credentials on it.
  - **Capacity.** Judge0 leaves ~880 MB free on a t3.small. Four JVMs plus
    Postgres do not fit in that.
  This is still a microservices project: microservices is about how the code is
  split (separate services, own data, network calls), not how many machines.
  Splitting further across ECS Fargate + RDS + ElastiCache would be ~$100+/mo for
  no benefit at this scale -- and Fargate cannot give Judge0 the cgroup v1 kernel
  setting it needs at all.
- Later, if timing fairness matters at real traffic: move off burstable t3 to a
  steady instance type (~$60/mo).

## DONE — step 1a: Judge0 is running

**The box described below was replaced on 2026-09-01 and terminated.** Judge0 now
runs on a Terraform-managed instance reachable only on the private network at
`http://10.0.1.136:2358`. Its public IP is deliberately not fixed (no Elastic IP)
and has already changed once, which is harmless because nothing addresses it that
way. `judge0/SERVER.md` still documents the language IDs and gotchas, which did
not change. The findings below are what the original hand-built box proved:

| case | verdict |
|---|---|
| correct answer | Accepted (0.016s) |
| wrong answer | Wrong Answer |
| infinite loop | Time Limit Exceeded |
| crash / memory hog / fork bomb | Runtime Error |
| network call / read /etc/shadow / write to disk | Runtime Error (blocked) |
| Java, C++ | Accepted |

Chose EC2 over hosted Judge0 once RapidAPI turned out to be $0.0017/submission
(fine for dev at ~$1, but ~$50/day at real traffic). AWS needed a card either way
and gives $200 credits, so the EC2 box is free for ~6 months AND is the server we
launch on.

## DONE — step 2: problems imported

109 problems from CodeContests, rating 800-1200 (Codeforces easy tier), in
`problems/`. 1,870 hidden tests + 300 public. CC BY 4.0 — see
`problems/ATTRIBUTION.md`; **the credit still has to appear in the product UI
before launch.**

Verified 5 problems end to end with reference solutions: 94/94 tests passed.
Tools: `tools/import_codecontests.py`, `tools/verify_problem.py`.

Decided: contest style (STDIN_STDOUT), player writes a whole program. The
`ioStyle` field in every `problem.json` leaves the door open for hand-written
LeetCode-style `FUNCTION` problems later without touching the loader.

### Latency finding — shapes step 3

Judge0 costs **~350ms of fixed overhead per test case** (fresh sandbox each time),
plus ~200ms network round trip to Stockholm. The code itself runs in ~25ms. With
2 workers on the t3.small:

| tests | wall time |
|---|---|
| 5 | 2.5s |
| 21 | 8.8s |
| 27 | 9.4s |

Nine seconds to decide a duel is too slow. Fixes for step 3, cheapest first:
1. **Stop at the first failing test** — most wrong answers fail early, so a wrong
   verdict comes back in ~1s. Does not help a *correct* submission, which must run
   everything, and those are the ones that decide the duel.
2. **Run the 3 public tests first** for instant "examples passed" feedback, then
   the hidden ones.
3. **Use fewer tests per duel** — all 25 stay in the repo, the duel runs the first
   ~12. Halves the wait. Tunable without re-importing.
4. More workers needs more vCPU; t3.small has 2. Bigger instances cost real money.

## SOLVED — the compile-per-test problem

Judge0 rebuilt a sandbox and recompiled the source for every test case, which dominated
everything. Fixed with a wrapper: one submission carries the player's code plus all the
inputs, compiles once, and runs their program per input as a subprocess.

| language | tests | before | after |
|---|---|---|---|
| Python | 21 | 5,655ms | **637ms** |
| C++ | 27 | 16,804ms | **1,711ms** |
| Java | 27 | ~37,000ms | **4,500ms** |

All three verified for correct / wrong / compile error / crash / infinite loop.
`versus.judging.use-wrapper: false` switches back to per-test submissions to compare.

Because a test now costs ~20ms rather than ~370ms, max-private-tests went back to 25 —
better judging AND a faster answer. **No language restriction needed at launch.**

Bug caught during the build, worth remembering: the first version shipped a SHA-256 of
each expected answer so the wrapper could stop early. For a "YES"/"NO" problem a player
could read those hashes and brute-force them instantly. Hashing is not hiding when the
input space is tiny. Removed — and it cost nothing, since early exit only mattered when a
test was expensive.

Remaining: the box is still CPU-saturated with ~3 concurrent submissions (2 vCPU). Not a
problem for one duel; will matter with real traffic.

## OPEN — before this is public

Ordered by what actually blocks a launch.

1. **No HTTPS.** Needs a domain name (~$10/yr); certificates are issued to names,
   not IP addresses. Passwords cross the wire readable until then, so **no real
   accounts should be created**. Caddy in front of the gateway is the easy path --
   it obtains and renews the certificate itself.
2. **No backups.** Postgres is a Docker volume on one instance, no snapshot. Lose
   the box and every account, rating and duel goes with it. `pg_dump` to S3 on a
   schedule is ~an hour and pennies a month. Supabase was considered and rejected:
   its free tier has no daily backups, and putting the database outside AWS adds
   20-40ms to every query in a latency-sensitive product.
3. **Capacity is estimated, never measured.** The judge box runs `COUNT=2` workers
   on 2 vCPU, so exactly two submissions are judged at once; a third queues.
   Arithmetic from measured per-language timings puts the ceiling near **20
   concurrent duels** before queueing decides matches instead of skill. A k6 load
   test is what turns that into a fact -- and it is also what decides whether the
   queue in step 7 is worth building at all.
4. **Single app instance only.** The matchmaking queue and live duel state are in
   duel-service's memory. A second instance would keep its own queue -- two players
   could both be waiting, on different instances, and never be matched. **A load
   balancer today would break matchmaking, not scale it.** Redis is already running
   and is where that state belongs. This blocks all horizontal scaling.
5. **No alerting.** Nothing reports that the site is down.
6. **No duel timer enforced.** `max-duration-minutes` is configured but unused, so
   a duel can run forever if both players go quiet.
7. **Barely any tests.** 14: EloTest (8) and TokenServiceTest (6), both pure logic
   with no database. Everything else is still verified by hand.
8. **Some problems are unplayable.** A few CodeContests statements contain
   `<image>` placeholders where the dataset stripped a diagram. Those are unfair in
   a duel and should be filtered out of the import.

## Operational notes

- **SSH is locked to `operator_cidr`,** and the home IP rotates -- it changed twice
  in one day. When SSH stops working, that is why:
  `terraform apply -var="operator_cidr=$(curl -s https://checkip.amazonaws.com)/32"`
- **`terraform.tfstate` is gitignored and exists only on the laptop.** Lose it and
  Terraform forgets it owns these servers. Teams solve this by moving state to S3.
- **`terraform destroy` / `apply` is the cheap way to run this.** AWS bills by the
  hour, so ~$35/month becomes roughly $4 if the boxes only run while being worked on.
- Test accounts on the live database: `smoketest01`, `guest-liveA`, `guest-liveB`.

## OPEN — problem quality pass
109 problems is plenty to build with, but they are unreviewed. Some will be poor duel
material (long stories, heavy input parsing). Worth a manual skim before launch.

## Writing one problem (if we go Style A)

Four things, ~30 min each:
1. Description — plain English, our own words. Classic problems are not owned by
   LeetCode; only their exact wording is. Two Sum is fair game.
2. Starter code — the empty function the player sees
3. One correct solution — ours, never shown, used only to generate answers
4. Test cases — a script makes 200 random inputs, runs #3, saves the answers.
   We never hand-write test cases.

Stored as files in the repo, not typed into the DB:

    problems/two-sum/
      problem.json      title, difficulty, limits
      description.md    what the player reads
      starter/python.py the empty function
      driver/python.py  our glue code (Style A only)
      tests/01.in 01.out 02.in 02.out ...

A loader reads these folders into Postgres on startup. Files because: editable in
an editor, tracked by git, and a dataset importer can later write folders in this
same shape without changing anything downstream.

---

## The services

| Service | Job |
|---|---|
| Gateway | Front door, routes requests |
| Auth | Login, accounts |
| Problem | Serves problems + test cases |
| Submission | Sends code to Judge0, saves verdicts |
| Duel | Matchmaking, live updates, state machine, who won |

## Build order

1. **Judge0 reachable + Java client** -- DONE
   [x] Judge0 running on EC2 (see judge0/SERVER.md). That first hand-built box
       was replaced by a Terraform-managed one at step 6 and terminated.
   [x] Java client in judge0-client/ -- Judge0Client.run() returns a Verdict.
       Base URL from JUDGE0_URL env var. Verified against Python/Java/C++.

2. **Problem service** -- DONE (folded into judge-service)
   [x] 109 problems + tests imported to problems/
   [x] Loader reads problems/ into Postgres on startup (109 in ~800ms)
   [x] GET /api/problems, /{slug}, /random

3. **Submission API**
   REST endpoint. Takes code + problem id. Runs every test case through Judge0.
   Returns verdict. Saves it. Synchronous — no queue.

4. **Duel service — THE PRODUCT** -- DONE
   [x] WebSocket at /ws/duel, FIFO matchmaking, match state machine
   [x] Live opponent progress (verdict + tests passed, never their code)
   [x] First correct answer wins; disconnect = forfeit
   [x] Duels and every attempt recorded in Postgres (its own `duel` schema)
   [x] Playable web UI at http://localhost:8082
   Verified: full duel alice vs bob, wrong answers both sides, alice solves at
   3.6s, both players correctly told who won. Forfeit verified separately.

5. **Supporting services** -- DONE
   [x] user-service (:8083) -- register/login, BCrypt, JWT, Elo rating, leaderboard
   [x] versus-auth -- shared token library; duel-service verifies with no network call
   [x] gateway (:8080) -- single front door; /internal/** deliberately not routed
   [x] duel-service takes identity from the token; guests may play but are unrated
   [x] CC BY 4.0 attribution now visible in the UI
   Verified: register, duplicate rejection, validation, login, identical message for
   wrong-password and unknown-user, token required + tamper rejected, internal endpoint
   403 without key, full rated duel alice beats bob +20/-20, Elo matches an independent
   implementation exactly.

6. **AWS deploy** -- DONE and applied 2026-09-01
   [x] Two t3.small EC2 boxes, not Fargate. Fargate + RDS + ElastiCache would be
       ~$100/mo more for no benefit at this scale, and Judge0 needs cgroup v1,
       which a managed container runtime will not give you.
   [x] 24 Terraform resources: VPC, subnet, IGW, routing, 2 security groups, key
       pair, 5 ECR repositories + cleanup policies, IAM role for image pulls,
       2 instances, 1 Elastic IP
   [x] Live at http://16.171.123.232 -- register, login, 109 problems, a full
       guest duel with a real Judge0 verdict, /internal/** 404 from outside
   [x] Old hand-built judge box terminated; no orphaned volumes or addresses
   [x] Frontend deployed: Next.js static export behind nginx, served from the
       gateway's own origin

   Four bugs the deploy found, all fixed at the source:
   - the judge bootstrap installed docker but not `unzip`, so fetching Judge0
     failed after the reboot
   - REGISTRY held a path, but `docker login` authenticates against a *host*;
     the `versus/` namespace belongs in the compose image references
   - `sudo -E` preserves HOME=/home/ubuntu, so docker looked for the registry
     credential in the wrong home -- "Login Succeeded" then every pull failing
   - the gateway catch-all pointed at duel-service, so the old UI was served

7. **Harden** — queue if load demands it, load test, chaos test, security doc,
   design doc

---

## Environment notes

- Default `java` on this Mac is 11. Java 21 is installed at
  `/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home`.
  Worth adding JAVA_HOME to `~/.zshrc`.
- Docker's image store got corrupted once when the disk filled. Fix was
  restarting Docker Desktop, which rebuilds it. Keep an eye on free space.
- `postgres:16.2` and `redis:7.2.4` images kept locally — this project needs them.
