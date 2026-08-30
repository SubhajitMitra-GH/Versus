-- Problems and their test cases are loaded from the problems/ directory on disk.
-- The files are the source of truth; this table is a queryable copy of them.
CREATE TABLE problems (
    id                  BIGSERIAL PRIMARY KEY,
    slug                TEXT        NOT NULL UNIQUE,
    title               TEXT        NOT NULL,
    description         TEXT        NOT NULL,
    difficulty          TEXT        NOT NULL,
    rating              INT         NOT NULL,
    tags                TEXT[]      NOT NULL DEFAULT '{}',

    -- STDIN_STDOUT: player writes a whole program.
    -- FUNCTION:     player fills in a function and we wrap it in driver code.
    -- Nothing is FUNCTION yet; the column exists so hand-written problems can be
    -- added later without a migration.
    io_style            TEXT        NOT NULL,

    time_limit_seconds  NUMERIC(5,3) NOT NULL,
    memory_limit_kb     INT         NOT NULL,
    description_chars   INT         NOT NULL,

    source_origin       TEXT,
    source_url          TEXT,
    source_license      TEXT,

    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Sorted easiest-and-shortest first: that is the order we hand problems to a duel.
CREATE INDEX idx_problems_rating ON problems (rating, description_chars);

CREATE TABLE test_cases (
    id              BIGSERIAL PRIMARY KEY,
    problem_id      BIGINT  NOT NULL REFERENCES problems (id) ON DELETE CASCADE,

    -- PUBLIC tests are shown in the UI as worked examples.
    -- PRIVATE tests are hidden and are what actually decides the verdict.
    kind            TEXT    NOT NULL CHECK (kind IN ('PUBLIC', 'PRIVATE')),

    -- Position within its kind. Tests run in this order, and because we stop at the
    -- first failure, ordering decides how fast a wrong answer is caught.
    ordinal         INT     NOT NULL,

    input           TEXT    NOT NULL,
    expected_output TEXT    NOT NULL,

    UNIQUE (problem_id, kind, ordinal)
);

CREATE INDEX idx_test_cases_problem ON test_cases (problem_id, kind, ordinal);

CREATE TABLE submissions (
    id               BIGSERIAL PRIMARY KEY,
    problem_id       BIGINT      NOT NULL REFERENCES problems (id),

    -- No users table yet (auth is step 5). Free text for now so duels can record who
    -- submitted; becomes a foreign key when accounts exist.
    player           TEXT        NOT NULL,

    language         TEXT        NOT NULL,
    source_code      TEXT        NOT NULL,

    verdict          TEXT        NOT NULL,
    tests_passed     INT         NOT NULL,
    tests_total      INT         NOT NULL,

    -- Slowest single test, which is what a time limit is really about.
    max_runtime_ms   INT,
    max_memory_kb    INT,

    -- Compiler error or stack trace, already trimmed for display.
    failure_message  TEXT,

    -- How long the player waited, wall clock. Judge0 overhead dominates this, so it is
    -- the number to watch when tuning duel responsiveness.
    judged_in_ms     INT         NOT NULL,

    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_submissions_problem ON submissions (problem_id, created_at DESC);
CREATE INDEX idx_submissions_player  ON submissions (player, created_at DESC);
