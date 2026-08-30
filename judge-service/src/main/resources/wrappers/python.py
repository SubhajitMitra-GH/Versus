# Versus test wrapper. Generated per submission; never written by a player.
#
# Judge0 charges a full sandbox build (and, for compiled languages, a full compile) per
# submission. Sending one submission per test case therefore pays that cost N times for
# no reason: the program is identical every time, only the input differs. This wrapper
# turns N submissions into one — Judge0 sets up a single sandbox, and inside it we run
# the player's program once per input as a cheap subprocess.
#
# The player's code runs as a child process, so each test still gets a clean process and
# no state leaks between tests. What is shared is the sandbox, which is fine: Judge0's
# real protections (no network, memory ceiling, process ceiling, read-only system) apply
# to the whole box and therefore to every test in it.
#
# SECURITY: nothing about the expected answers is in here — not the answers, and not a
# hash of them. The player's code runs in this same sandbox and can read this file.
#
# An earlier version shipped a SHA-256 of each expected output so the wrapper could stop
# early on a mismatch. That was broken: for a problem whose answer is "YES" or "NO", or a
# small integer, a submission could read the hashes and brute-force them in microseconds,
# then print the answers it never computed. Hashing is not hiding when the input space is
# tiny.
#
# Dropping it costs nothing. Early exit only ever mattered because a Judge0 sandbox costs
# ~370ms per test; in here a test is a ~20ms subprocess, so running all of them is
# cheaper than the trick was. We still stop early on a crash or a timeout — that needs no
# knowledge of the correct answer. Correctness is judged on the server.
import base64, json, subprocess, sys, time

PLAYER_SOURCE_B64 = "__PLAYER_SOURCE__"
INPUTS_B64 = __INPUTS__
TIME_LIMIT_SECONDS = __TIME_LIMIT__
MAX_OUTPUT_BYTES = 200_000
RESULT_MARKER = "__VERSUS_RESULT__"


def main():
    with open("player_program.py", "wb") as handle:
        handle.write(base64.b64decode(PLAYER_SOURCE_B64))

    results = []
    for encoded_input in INPUTS_B64:
        stdin_bytes = base64.b64decode(encoded_input)
        started = time.perf_counter()

        try:
            completed = subprocess.run(
                [sys.executable, "player_program.py"],
                input=stdin_bytes,
                capture_output=True,
                timeout=TIME_LIMIT_SECONDS,
            )
        except subprocess.TimeoutExpired:
            results.append({"status": "TIMEOUT",
                            "ms": int(TIME_LIMIT_SECONDS * 1000)})
            break
        except Exception as error:                     # noqa: BLE001
            results.append({"status": "HARNESS_ERROR", "ms": 0,
                            "stderr": base64.b64encode(
                                str(error).encode()).decode()})
            break

        elapsed_ms = int((time.perf_counter() - started) * 1000)

        if completed.returncode != 0:
            results.append({
                "status": "ERROR",
                "ms": elapsed_ms,
                "exit": completed.returncode,
                "stderr": base64.b64encode(completed.stderr[:4000]).decode(),
            })
            break

        results.append({
            "status": "OK",
            "ms": elapsed_ms,
            "stdout": base64.b64encode(completed.stdout[:MAX_OUTPUT_BYTES]).decode(),
        })

    # A marker line, because anything the player's program writes to *our* stdout would
    # otherwise be indistinguishable from our report. Their output is captured, not
    # inherited, so this is belt-and-braces.
    sys.stdout.write("\n" + RESULT_MARKER + "\n")
    sys.stdout.write(json.dumps(results))


if __name__ == "__main__":
    main()
