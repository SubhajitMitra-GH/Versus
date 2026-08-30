# Problem attribution

Every problem in this directory was imported from the **CodeContests** dataset
published by Google DeepMind.

- Dataset: https://huggingface.co/datasets/deepmind/code_contests
- Repository: https://github.com/google-deepmind/code_contests
- Problem statements and test cases: **CC BY 4.0**
  (https://creativecommons.org/licenses/by/4.0/)
- Dataset code: Apache 2.0

The problems themselves originate from public programming contests. Each
`problem.json` records its origin and a link back to the original under
`source`. The problems currently imported all come from **Codeforces**
(http://codeforces.com).

## What CC BY 4.0 requires of us

Attribution. We must credit the source and note the licence wherever these
problems are shown. In practice that means a visible credit in the product —
on the problem page or in a site-wide credits page — naming CodeContests and
linking to the licence.

**This is not yet in the product UI.** It must be there before launch.

## Regenerating

    ./.venv/bin/python tools/import_codecontests.py --max-rating 1200

Reads the parquet files in `data/raw/` (gitignored, not committed — download
them from the HuggingFace link above) and rewrites this directory.
