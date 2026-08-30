# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Competitive programmers — people already fluent on Codeforces, LeetCode, AtCoder.
They read a statement, parse their own input, and write a whole program. They want
speed, density and keyboard control; they do not want tutorials, encouragement
copy, or an interface that slows the first keystroke. A beginner should not be
lost, but the experienced player sets the pace.

Guests may play without an account. They duel unrated and their name is prefixed
`guest-` so it can never collide with a registered player.

## Product Purpose

Two players receive the same problem at the same instant. First correct solution
wins. The duel is the product; problems, judging, auth and rating exist to serve
it. Success is a duel that feels like a race against a person, not a form
submission — the opponent's progress must be felt while you are still typing.

## Positioning

Head-to-head realtime is the mechanism. LeetCode and Codeforces are either solo
practice or scheduled multi-hour contests; neither gives you a 5–15 minute duel
against one named opponent whose test-pass count you watch climb in real time.
The live opponent channel — verdict and tests-passed, never their source code —
is the thing a neighbouring product could not truthfully copy without building it.

## Operating Context

Desktop, keyboard, one long uninterrupted sitting of 5–15 minutes. Almost always
a wide screen: the player needs statement and editor visible together, and the
opponent's state visible without leaving either. Sessions are short, deliberate
and repeated — a player queues again immediately after a duel ends.

## Capabilities and Constraints

Confirmed and working today:

- 109 problems, Codeforces rating 800–1200, contest style (STDIN/STDOUT), the
  player writes a whole program. 1,870 hidden tests, 300 public examples.
- Three languages: Python, Java, C++. All fast enough to use at launch
  (Python 21 tests 0.6s, C++ 27 tests 1.7s, Java 27 tests 4.5s).
- Judging is real, via self-hosted Judge0 on EC2. Verdicts: ACCEPTED,
  WRONG_ANSWER, COMPILE_ERROR, RUNTIME_ERROR, TIME_LIMIT_EXCEEDED.
- Realtime over one WebSocket at `/ws/duel`. Client sends JOIN, SUBMIT, PING.
  Server sends CONNECTED, QUEUED, MATCH_FOUND, JUDGING, RESULT,
  OPPONENT_PROGRESS, MATCH_OVER, ERROR.
- FIFO matchmaking, first correct answer wins, disconnect forfeits.
- Elo ratings; only duels between two signed-in players move rating.
- REST: `/api/auth/register`, `/api/auth/login`, `/api/users/me`,
  `/api/users/leaderboard`, `/api/problems`, `/api/problems/{slug}`,
  `/api/problems/random`, `/api/submissions`, `/api/duels/recent`.
- Everything reaches the browser through one gateway on :8080.

Constraints that bind design:

- Opponent source code must never be shown. Only verdict and tests passed.
- Judging is not instant. JUDGING → RESULT has a real gap (0.6s–4.5s), and the
  interface must hold tension across it rather than appear frozen.
- The judge box saturates at roughly 3 concurrent submissions (2 vCPU).
- No HTTPS yet, so no real accounts exist on the deployed box.
- `max-duration-minutes` is configured but not enforced; there is no duel timer
  today. Do not present a countdown the server does not honour.

## Brand Commitments

Name: **Versus**. CC BY 4.0 attribution for the CodeContests problem set must stay
visible in the UI (see `problems/ATTRIBUTION.md`) — this is a licence obligation,
not a preference.

## Evidence on Hand

Real, in this repository: 109 problems with statements and tests; a working
judging pipeline with measured timings; a working duel recorded end to end
(alice beat bob at 3.6s, ratings moved +20/-20, verified against an independent
Elo implementation). Leaderboard and rating data are real but currently thin —
there is no user base yet. Do not fabricate player counts, duel volume,
testimonials, or rankings; demonstration data must be labelled as such.

## Product Principles

1. The duel is the product. Everything else is plumbing.
2. Show the opponent's pressure, never their code.
3. The first keystroke should be reachable in seconds; no ceremony before play.
4. Never display a rule the server does not actually enforce.
5. Buy the plumbing, build the game — Judge0 judges, we do not write a judge.

## Accessibility & Inclusion

Keyboard-first: the whole duel loop (queue, type, submit) must be reachable
without a mouse. Verdict state must never be conveyed by colour alone — a red/green
distinction has to carry a label or shape as well, since the verdict is the single
most important signal on the screen.
