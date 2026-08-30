-- Match history. Deliberately holds no foreign keys into judge-service's tables:
-- the two services own separate data and are deployed separately, so the link is by
-- value (problem slug, submission id) rather than by database reference.
CREATE TABLE duels (
    id              BIGSERIAL PRIMARY KEY,
    problem_slug    TEXT        NOT NULL,

    player_a        TEXT        NOT NULL,
    player_b        TEXT        NOT NULL,

    -- NULL until the duel ends, and stays NULL for a draw or an abandoned match.
    winner          TEXT,

    -- SOLVED       — someone got it right first
    -- FORFEIT      — the other player disconnected
    -- ABANDONED    — both left without a winner
    end_reason      TEXT,

    started_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    ended_at        TIMESTAMPTZ
);

CREATE INDEX idx_duels_player_a ON duels (player_a, started_at DESC);
CREATE INDEX idx_duels_player_b ON duels (player_b, started_at DESC);

-- Every attempt made during a duel. This is what makes a match reviewable afterwards,
-- and what a rating system will eventually read.
CREATE TABLE duel_attempts (
    id              BIGSERIAL PRIMARY KEY,
    duel_id         BIGINT      NOT NULL REFERENCES duels (id) ON DELETE CASCADE,
    player          TEXT        NOT NULL,
    verdict         TEXT        NOT NULL,
    tests_passed    INT         NOT NULL,
    tests_total     INT         NOT NULL,

    -- id of the row in judge-service's submissions table; no FK, different database owner
    submission_id   BIGINT,

    -- milliseconds from the start of the duel, which is the number that decides a race
    at_ms           INT         NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_duel_attempts_duel ON duel_attempts (duel_id, at_ms);
