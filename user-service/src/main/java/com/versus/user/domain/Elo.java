package com.versus.user.domain;

/**
 * Elo rating — the same maths chess uses.
 *
 * <p>The idea in one line: <b>you gain a lot for beating someone better than you, and very
 * little for beating someone worse.</b> Ratings therefore converge on real skill instead of
 * rewarding whoever plays the most.
 *
 * <p>Two steps. First, work out the expected result from the rating gap — a 400-point gap
 * means the favourite is expected to win about 91% of the time. Then move each player's
 * rating by however much reality differed from that expectation, scaled by K.
 */
public final class Elo {

    /**
     * How far a single result can move a rating.
     *
     * <p>New players use a big K so they reach their real level in a handful of duels
     * instead of grinding there over hundreds. Once settled, a smaller K keeps ratings
     * stable and stops one unlucky match erasing weeks of play.
     */
    private static final int K_NEW_PLAYER = 40;
    private static final int K_ESTABLISHED = 20;
    private static final int PROVISIONAL_DUELS = 15;

    private Elo() {
    }

    /** Chance {@code rating} beats {@code opponentRating}, from 0 to 1. */
    public static double expectedScore(int rating, int opponentRating) {
        return 1.0 / (1.0 + Math.pow(10, (opponentRating - rating) / 400.0));
    }

    /**
     * @param actualScore 1 for a win, 0 for a loss (0.5 would be a draw, which duels
     *                    cannot currently produce)
     * @return the player's new rating
     */
    public static int newRating(int rating, int opponentRating, double actualScore, int duelsPlayed) {
        int k = duelsPlayed < PROVISIONAL_DUELS ? K_NEW_PLAYER : K_ESTABLISHED;
        double expected = expectedScore(rating, opponentRating);
        // Floor at 100: a rating that can reach zero or go negative reads as broken, and
        // nothing useful happens down there anyway.
        return Math.max(100, (int) Math.round(rating + k * (actualScore - expected)));
    }
}
