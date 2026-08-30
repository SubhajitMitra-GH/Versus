# Problems

One folder per problem. Committed to git so problems diff, review, and roll back
like code.

    <slug>/
      problem.json        title, difficulty, rating, tags, limits, attribution
      description.md      the statement shown to the player
      tests/public/NN.in  + NN.out    examples, shown in the UI
      tests/private/NN.in + NN.out    hidden, used to decide the verdict

`index.json` lists every problem, sorted easiest-and-shortest first — that ordering
is deliberate, the top of the list is the best duel material.

## ioStyle

`problem.json` carries an `ioStyle` field:

- `STDIN_STDOUT` — the player writes a whole program that reads input and prints
  output. Everything imported from CodeContests is this.
- `FUNCTION` — the player fills in a function body and we wrap it in driver code
  (the LeetCode/NeetCode feel). Nothing uses this yet.

The field exists so hand-written `FUNCTION` problems can be dropped into this same
directory later without changing the loader or anything downstream.

## Verifying a problem

Runs a reference solution against every test:

    ./.venv/bin/python tools/verify_problem.py <slug> path/to/solution.py

Worth doing whenever the import settings change.
