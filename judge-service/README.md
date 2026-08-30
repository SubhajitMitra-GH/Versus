# judge-service

Owns problems, test cases, submissions and verdicts. Talks to Judge0 on EC2.

## Run it

    docker compose up -d                    # Postgres :5433, Redis :6380
    export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home
    mvn -q clean install -DskipTests
    java -jar judge-service/target/judge-service.jar

Problems load from `../problems` on startup (109 of them, ~800ms).

## Endpoints

| | |
|---|---|
| `GET /health` | judge0 reachable + problem count |
| `GET /api/problems?limit=20` | list, easiest and shortest first |
| `GET /api/problems/{slug}` | one problem + its public examples |
| `GET /api/problems/random?minRating=800&maxRating=1000` | what a duel picks |
| `POST /api/submissions` | judge code, return a verdict |

Submit:

    curl -X POST localhost:8081/api/submissions -H 'Content-Type: application/json' -d '{
      "problemSlug": "339-a-helpful-maths",
      "language": "PYTHON",
      "sourceCode": "p=input().split(\"+\")\np.sort()\nprint(\"+\".join(p))",
      "player": "subhajit"
    }'

Private test cases are never served over the API — only the verdict and how many passed.

## Why one service, not two

The plan lists Problem and Submission as separate services. They are one deployable
here because judging a submission needs the problem's hidden tests on every call:
splitting them means a network hop on the hot path for no benefit at this size. The
duel service will be genuinely separate — different data, different lifecycle.

Still microservices: this owns the judging domain end to end and knows nothing about
matches, players or ratings.

## Speed: the wrapper

Judge0 builds a fresh sandbox — and for compiled languages runs a fresh compile — for
every submission. Sending one submission per test therefore pays that toll N times to run
an identical program. The player's code itself takes ~25ms.

`WrappedRunner` sends **one** submission instead: a wrapper program of ours carrying the
player's source and every input, which runs their program once per input as a subprocess.
One sandbox, one compile, N cheap process spawns.

Measured on the t3.small, same problems, before and after:

| language | tests | one submission per test | wrapped |
|---|---|---|---|
| Python | 21 | 5,655ms | **637ms** |
| C++ | 27 | 16,804ms | **1,711ms** |
| Java | 27 | ~37,000ms | **4,500ms** |

Wrappers live in `src/main/resources/wrappers/`. A language with no wrapper falls back to
one submission per test automatically, so adding one is additive and safe.

Because a test now costs ~20ms instead of ~370ms, `max-private-tests` went back up to 25 —
we get better judging *and* a faster answer.

### Two things the wrapper gives up

- **Per-test isolation.** All tests share one sandbox, so a submission that exhausts the
  box's memory takes the whole run down instead of failing one test. Judge0's real
  protections — no network, memory ceiling, process ceiling, read-only filesystem — still
  apply to the box and therefore to every test in it.
- **Judge0's own output comparison.** We compare on the server now, which is where it
  belongs anyway.

### Security note worth keeping

The wrapper carries the inputs and nothing else. An earlier version shipped a SHA-256 of
each expected output so it could stop early on a mismatch — that was unsound. For a
problem answered "YES"/"NO" or with a small integer, a submission could read those hashes
out of the wrapper file and brute-force them in microseconds, then print answers it never
computed. Hashing hides nothing when the input space is tiny.

Removing it cost almost nothing: early exit only mattered when a test was a 370ms sandbox.
Crashes and timeouts still stop the run early, and neither needs knowledge of the answer.
