"""
Runs a reference solution against every test of an imported problem.

This is a data-quality check, not part of the product: it proves an imported problem
is actually solvable and that its expected outputs match what a correct program prints.
An import that silently produced unsolvable problems would be very expensive to discover
later, from a player's bug report.

Uses Judge0's BATCH endpoint — all tests go in one request instead of one round trip
each. From here to Stockholm a round trip is ~300ms, so 18 sequential tests would take
6 seconds; batched it is under one. The submission service will need this same trick.

Usage: ./.venv/bin/python tools/verify_problem.py <slug> <solution-file> [language]
"""
import base64, json, pathlib, sys, time, urllib.request

JUDGE0 = "http://16.171.175.7:2358"
LANGUAGE_IDS = {"python": 71, "java": 62, "cpp": 54, "c": 50, "javascript": 63, "go": 60}
BATCH_SIZE = 20
STATUS = {3: "ACCEPTED", 4: "WRONG_ANSWER", 5: "TIME_LIMIT_EXCEEDED",
          6: "COMPILATION_ERROR", 13: "INTERNAL_ERROR", 14: "EXEC_FORMAT_ERROR"}


def b64(text):
    return base64.b64encode(text.encode()).decode()


def unb64(value):
    return base64.b64decode(value).decode(errors="replace") if value else ""


def post(url, payload):
    request = urllib.request.Request(
        url, data=json.dumps(payload).encode(), headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(request, timeout=120))


def load_tests(problem_dir):
    tests = []
    for kind in ("public", "private"):
        directory = problem_dir / "tests" / kind
        for infile in sorted(directory.glob("*.in")):
            outfile = infile.with_suffix(".out")
            tests.append((f"{kind}/{infile.stem}",
                          infile.read_text(), outfile.read_text()))
    return tests


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    slug, solution_path = sys.argv[1], sys.argv[2]
    language = sys.argv[3] if len(sys.argv) > 3 else "python"

    problem_dir = pathlib.Path("problems") / slug
    meta = json.loads((problem_dir / "problem.json").read_text())
    source = pathlib.Path(solution_path).read_text()
    tests = load_tests(problem_dir)

    print(f"{meta['title']}  (rating {meta['rating']}, {len(tests)} tests, "
          f"{meta['timeLimitSeconds']}s limit)")

    submissions = [{
        "language_id": LANGUAGE_IDS[language],
        "source_code": b64(source),
        "stdin": b64(stdin),
        "expected_output": b64(expected),
        "cpu_time_limit": meta["timeLimitSeconds"],
        "memory_limit": meta["memoryLimitKb"],
    } for _, stdin, expected in tests]

    started = time.time()

    # Judge0 refuses batches larger than MAX_SUBMISSION_BATCH_SIZE (20 by default), so
    # chunk rather than raising the server's limit — chunking works against any Judge0,
    # including a hosted one whose config we do not control.
    tokens = []
    for chunk in (submissions[i:i + BATCH_SIZE] for i in range(0, len(submissions), BATCH_SIZE)):
        tokens += [s["token"] for s in
                   post(f"{JUDGE0}/submissions/batch?base64_encoded=true", {"submissions": chunk})]

    # The batch endpoint does not support wait=true, so poll until nothing is queued (1)
    # or processing (2) any more.
    results = []
    for _ in range(150):
        results = []
        for chunk in (tokens[i:i + BATCH_SIZE] for i in range(0, len(tokens), BATCH_SIZE)):
            url = (f"{JUDGE0}/submissions/batch?tokens={','.join(chunk)}&base64_encoded=true"
                   "&fields=status_id,stdout,stderr,time,memory")
            results += json.load(urllib.request.urlopen(url, timeout=60))["submissions"]
        if all(r["status_id"] > 2 for r in results):
            break
        time.sleep(0.4)
    else:
        sys.exit("timed out waiting for Judge0")

    elapsed = time.time() - started
    failures = [(name, r) for (name, _, _), r in zip(tests, results) if r["status_id"] != 3]
    slowest = max((r["time"] and float(r["time"]) or 0) for r in results)

    print(f"passed {len(tests) - len(failures)}/{len(tests)} "
          f"in {elapsed:.1f}s wall, slowest test {slowest:.3f}s")

    for name, r in failures[:5]:
        print(f"  FAIL {name}: {STATUS.get(r['status_id'], r['status_id'])}")
        if r.get("stderr"):
            print(f"       {unb64(r['stderr']).strip().splitlines()[0][:100]}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
