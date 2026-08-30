-- user-service owns the "users" schema. judge-service owns "public", duel-service owns
-- "duel". Each service can only reach its own tables without qualifying them, so the
-- service boundary is enforced by the database rather than by convention.
CREATE TABLE accounts (
    id              BIGSERIAL PRIMARY KEY,

    -- Case-insensitive uniqueness: "Alice" and "alice" must not be two people, or an
    -- impersonation is one capital letter away.
    username        TEXT        NOT NULL,
    username_lower  TEXT        NOT NULL UNIQUE,

    -- BCrypt hash. Never the password itself, and never a plain SHA — BCrypt is
    -- deliberately slow, which is what makes stolen hashes expensive to crack.
    password_hash   TEXT        NOT NULL,

    -- Elo. 1200 is the conventional starting point: high enough that a new player can
    -- lose without hitting a floor, low enough to climb visibly.
    rating          INT         NOT NULL DEFAULT 1200,
    duels_played    INT         NOT NULL DEFAULT 0,
    duels_won       INT         NOT NULL DEFAULT 0,

    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Leaderboard reads this constantly; duels_played breaks ties toward the more active player.
CREATE INDEX idx_accounts_rating ON accounts (rating DESC, duels_played DESC);

-- Every rating change, so a player can see why their number moved and so a bug in the
-- rating maths can be reconstructed rather than guessed at.
CREATE TABLE rating_changes (
    id            BIGSERIAL PRIMARY KEY,
    account_id    BIGINT      NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    duel_id       BIGINT      NOT NULL,      -- duel-service's id; no FK, different owner
    opponent      TEXT        NOT NULL,
    won           BOOLEAN     NOT NULL,
    rating_before INT         NOT NULL,
    rating_after  INT         NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_rating_changes_account ON rating_changes (account_id, created_at DESC);
