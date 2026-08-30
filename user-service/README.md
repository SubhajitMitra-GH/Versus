# user-service

Accounts, sign-in, and ratings. Port 8083. Owns the `users` Postgres schema.

## Endpoints

| | |
|---|---|
| `POST /api/auth/register` | `{username, password}` → `{token}` |
| `POST /api/auth/login` | same → `{token}` |
| `GET /api/users/me` | needs `Authorization: Bearer <token>` |
| `GET /api/users/leaderboard` | top players by rating |
| `POST /internal/ratings/duel` | duel-service only, needs `X-Internal-Key` |

## How sign-in works

Login returns a **JWT** — a small signed token saying "this is alice". Every other
service can verify it using the shared secret, with **no call back to this service**.
That is the whole point: duel-service confirms who you are from the token alone, on
every WebSocket connection, without a network round trip.

The signature is what makes it safe. Editing the username inside a token breaks the
signature, and verification fails.

## Security decisions worth keeping

- **Passwords are BCrypt hashed**, never stored or logged. BCrypt is deliberately slow,
  which is what makes a stolen database expensive to crack.
- **Wrong password and unknown username return the identical message.** Telling them
  apart lets an attacker enumerate which usernames exist, and helps a genuine user not
  at all.
- **Usernames are unique case-insensitively.** Otherwise "Alice" and "alice" are two
  people and impersonation is one capital letter away.
- **The internal rating endpoint uses a constant-time key comparison.** `String.equals`
  returns as soon as two characters differ, and that timing difference can leak a secret
  one character at a time.
- **Both defaults in `application.yml` are development-only** and say so. `JWT_SECRET`
  and `INTERNAL_API_KEY` must come from the environment before this is deployed —
  anyone holding the JWT secret can mint a token for any player.

## Rating: Elo

Same maths chess uses. In one line: **you gain a lot for beating someone better than
you, and very little for beating someone worse.**

    expected = 1 / (1 + 10^((opponentRating - yourRating) / 400))
    newRating = yourRating + K × (actualScore - expected)

Verified against an independent implementation: 15 straight wins from 1200 vs 1200
gives 1361 / 1039 in both.

| situation | rating change |
|---|---|
| beat an equal | +20 |
| beat someone 400 below | **+2** |
| beat someone 400 above | **+18** |

**K** is how far one result can move you. New players use 40 so they reach their real
level in a handful of duels; after 15 duels it drops to 20 so one unlucky match cannot
erase weeks of play.

Both ratings are read **before** either is written. Updating the winner first and then
computing the loser against the winner's new rating would make the two changes stop
cancelling out — ratings would quietly inflate.

Every change is written to `rating_changes`, so a player can see why their number moved
and a bug in the maths can be reconstructed rather than guessed at.
