"""
Turns the CodeContests parquet dump into our problem folders.

One folder per problem, plain files, committed to git:

    problems/<slug>/
        problem.json        metadata (title, limits, counts, attribution)
        description.md      the statement the player reads
        tests/public/NN.in  + NN.out    shown as examples
        tests/private/NN.in + NN.out    hidden, used to judge

Why files and not straight into Postgres: they diff in git, they are editable in an
editor, and a hand-written problem can be dropped in by making the same folder shape.
The loader that fills Postgres reads this format and neither knows nor cares where a
problem came from.

Usage:  ./.venv/bin/python tools/import_codecontests.py [--max-rating 1200] [--limit N]
"""
import argparse, glob, json, pathlib, re, shutil, sys
import pyarrow.parquet as pq

# A duel runs every private test before it can say "correct". Each test is one call to
# Judge0, so the count is a latency budget, not a quality dial. 25 is plenty to catch a
# wrong answer and keeps a submission under a second or so.
MAX_PRIVATE_TESTS = 25
MAX_PUBLIC_TESTS = 3

# A test whose input is enormous is a bad duel problem regardless of difficulty: it is
# slow to ship to the judge and usually means the problem is about I/O speed.
MAX_TEST_BYTES = 100_000

# Judge0 caps memory_limit at 512000 KB.
MAX_MEMORY_KB = 512_000

DIFFICULTY_NAMES = {0: "UNKNOWN", 1: "EASY", 2: "MEDIUM", 3: "HARD"}
SOURCE_NAMES = {0: "unknown", 1: "Description2Code", 2: "Codeforces",
                3: "CodeChef", 4: "HackerEarth", 5: "AtCoder", 6: "Aizu"}

COLUMNS = ["name", "description", "public_tests", "private_tests", "difficulty",
           "cf_contest_id", "cf_index", "cf_rating", "cf_tags", "time_limit",
           "memory_limit_bytes", "source", "is_description_translated"]


def slugify(name: str) -> str:
    """'1060_A. Phone Numbers' -> '1060-a-phone-numbers'"""
    s = name.lower().replace("_", "-").replace(".", " ")
    s = re.sub(r"[^a-z0-9]+", "-", s).strip("-")
    return re.sub(r"-{2,}", "-", s)


def title_of(name: str) -> str:
    """'1060_A. Phone Numbers' -> 'Phone Numbers'"""
    return name.split(".", 1)[1].strip() if "." in name else name.strip()


def usable_tests(tests, limit):
    """Drops tests that are oversized or empty, then takes at most `limit`."""
    kept = []
    for inp, out in zip(tests["input"], tests["output"]):
        if out is None or inp is None:
            continue
        if len(inp) > MAX_TEST_BYTES or len(out) > MAX_TEST_BYTES:
            continue
        kept.append((inp, out))
        if len(kept) >= limit:
            break
    return kept


def write_tests(directory: pathlib.Path, tests):
    directory.mkdir(parents=True, exist_ok=True)
    for i, (inp, out) in enumerate(tests, start=1):
        (directory / f"{i:02d}.in").write_text(inp, encoding="utf-8")
        (directory / f"{i:02d}.out").write_text(out, encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--max-rating", type=int, default=1200)
    ap.add_argument("--min-rating", type=int, default=1)
    ap.add_argument("--limit", type=int, default=0, help="0 = no cap")
    ap.add_argument("--out", default="problems")
    ap.add_argument("--raw", default="data/raw")
    args = ap.parse_args()

    files = sorted(glob.glob(f"{args.raw}/*.parquet"))
    if not files:
        sys.exit(f"No parquet files in {args.raw}/ — download them first.")

    out_root = pathlib.Path(args.out)
    if out_root.exists():
        shutil.rmtree(out_root)
    out_root.mkdir(parents=True)

    written, skipped = [], []

    for path in files:
        for row in pq.read_table(path, columns=COLUMNS).to_pylist():
            rating = row["cf_rating"] or 0
            if not (args.min_rating <= rating <= args.max_rating):
                continue
            if row.get("is_description_translated"):
                skipped.append((row["name"], "machine-translated description"))
                continue

            public = usable_tests(row["public_tests"], MAX_PUBLIC_TESTS)
            private = usable_tests(row["private_tests"], MAX_PRIVATE_TESTS)

            # No hidden tests means anyone can hardcode the visible answers. Unusable.
            if not private:
                skipped.append((row["name"], "no usable private tests"))
                continue

            slug = slugify(row["name"])
            folder = out_root / slug
            folder.mkdir(parents=True, exist_ok=True)

            (folder / "description.md").write_text(row["description"].strip() + "\n",
                                                   encoding="utf-8")
            write_tests(folder / "tests" / "public", public)
            write_tests(folder / "tests" / "private", private)

            tl = row["time_limit"] or {}
            seconds = (tl.get("seconds") or 0) + (tl.get("nanos") or 0) / 1e9
            memory_kb = min((row["memory_limit_bytes"] or 0) // 1024 or 256_000,
                            MAX_MEMORY_KB)
            contest_id, index = row["cf_contest_id"], row["cf_index"]

            metadata = {
                "slug": slug,
                "title": title_of(row["name"]),
                "difficulty": DIFFICULTY_NAMES.get(row["difficulty"], "UNKNOWN"),
                "rating": rating,
                "tags": list(row["cf_tags"] or []),
                # How the player's code receives input. Everything from this dataset is
                # a whole program reading stdin. Hand-written problems will say FUNCTION
                # and carry driver code — the loader keys off this field.
                "ioStyle": "STDIN_STDOUT",
                "timeLimitSeconds": round(seconds, 3) or 2.0,
                "memoryLimitKb": memory_kb,
                "descriptionChars": len(row["description"]),
                "publicTestCount": len(public),
                "privateTestCount": len(private),
                "source": {
                    "dataset": "deepmind/code_contests",
                    "license": "CC BY 4.0",
                    "origin": SOURCE_NAMES.get(row["source"], "unknown"),
                    "originalName": row["name"],
                    "url": (f"https://codeforces.com/problemset/problem/{contest_id}/{index}"
                            if contest_id and index else None),
                },
            }
            (folder / "problem.json").write_text(
                json.dumps(metadata, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
            written.append(metadata)

            if args.limit and len(written) >= args.limit:
                break
        if args.limit and len(written) >= args.limit:
            break

    written.sort(key=lambda m: (m["rating"], m["descriptionChars"]))
    (out_root / "index.json").write_text(json.dumps(
        [{k: m[k] for k in ("slug", "title", "difficulty", "rating", "tags",
                            "ioStyle", "descriptionChars", "publicTestCount",
                            "privateTestCount")} for m in written],
        indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    print(f"imported {len(written)} problems into {out_root}/")
    print(f"skipped  {len(skipped)}")
    for name, why in skipped[:5]:
        print(f"   - {name}: {why}")
    if written:
        tests = sum(m["privateTestCount"] for m in written)
        print(f"\nratings: {written[0]['rating']} to {written[-1]['rating']}")
        print(f"private tests total: {tests} (avg {tests // len(written)}/problem)")
        print(f"\nshortest 5 (best duel candidates):")
        for m in written[:5]:
            print(f"   [{m['rating']}] {m['title'][:42]:44} {m['descriptionChars']:5} chars"
                  f"  {m['privateTestCount']:3} tests")


if __name__ == "__main__":
    main()
