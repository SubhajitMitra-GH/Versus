package com.versus.user.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rating maths, pinned down.
 *
 * <p>These numbers were checked by hand against an independent Elo implementation while
 * the rating service was built. This class is what stops that agreement quietly rotting:
 * the maths has no database and no framework, so every case here runs in microseconds and
 * there is no excuse for not covering the edges.
 */
class EloTest {

    private static final int STARTING = 1200;
    private static final int PROVISIONAL = 0;   // a brand new player, K = 40
    private static final int ESTABLISHED = 15;  // 15 duels played, K = 20

    @Test
    @DisplayName("evenly matched players have a 50% expected score")
    void evenlyMatched() {
        assertEquals(0.5, Elo.expectedScore(1200, 1200), 0.0001);
    }

    @Test
    @DisplayName("a 400-point lead means roughly a 91% chance of winning")
    void fourHundredPointGap() {
        // 400 points is the classic Elo yardstick: ten times more likely to win.
        assertEquals(0.909, Elo.expectedScore(1600, 1200), 0.001);
        // The two players' expectations must always add up to a whole result.
        assertEquals(1.0,
                Elo.expectedScore(1600, 1200) + Elo.expectedScore(1200, 1600),
                0.0001);
    }

    @Test
    @DisplayName("beating someone far stronger is worth far more than beating someone weaker")
    void rewardScalesWithOpponentStrength() {
        int beatingStronger = Elo.newRating(1200, 1600, 1, PROVISIONAL) - 1200;
        int beatingWeaker   = Elo.newRating(1600, 1200, 1, PROVISIONAL) - 1600;

        assertEquals(36, beatingStronger);
        assertEquals(4, beatingWeaker);

        // The whole point of Elo: ratings track skill rather than rewarding whoever
        // farms the most easy wins.
        assertTrue(beatingStronger > beatingWeaker * 5,
                "an upset should be worth many times an expected win");
    }

    @Test
    @DisplayName("between equal players, the winner gains exactly what the loser drops")
    void equalPlayersAreZeroSum() {
        int winner = Elo.newRating(STARTING, STARTING, 1, ESTABLISHED);
        int loser  = Elo.newRating(STARTING, STARTING, 0, ESTABLISHED);

        assertEquals(1210, winner);
        assertEquals(1190, loser);
        assertEquals(winner - STARTING, STARTING - loser);
    }

    @Test
    @DisplayName("a new player's rating moves twice as fast as an established one's")
    void newPlayersMoveFaster() {
        int newPlayerGain     = Elo.newRating(STARTING, STARTING, 1, PROVISIONAL) - STARTING;
        int establishedGain   = Elo.newRating(STARTING, STARTING, 1, ESTABLISHED) - STARTING;

        assertEquals(20, newPlayerGain);      // K = 40, half of it on an even match
        assertEquals(10, establishedGain);    // K = 20
    }

    @Test
    @DisplayName("the faster K applies up to the 15th duel and not after it")
    void kSwitchesAtExactlyFifteenDuels() {
        // The boundary is where an off-by-one would hide, so both sides are asserted.
        assertEquals(20, Elo.newRating(STARTING, STARTING, 1, 14) - STARTING);
        assertEquals(10, Elo.newRating(STARTING, STARTING, 1, 15) - STARTING);
    }

    @Test
    @DisplayName("a rating never falls below 100, however badly the duel went")
    void ratingsHaveAFloor() {
        // Without the floor this player would land on 90.
        assertEquals(100, Elo.newRating(100, 100, 0, ESTABLISHED));
        // And repeated losses must not walk it negative.
        assertEquals(100, Elo.newRating(100, 3000, 0, PROVISIONAL));
    }

    @Test
    @DisplayName("winning never lowers a rating and losing never raises one")
    void resultsMoveInTheRightDirection() {
        // Swept across the whole rating range rather than spot-checked, because a sign
        // error would only show up at particular gaps.
        for (int rating = 200; rating <= 2800; rating += 200) {
            for (int opponent = 200; opponent <= 2800; opponent += 200) {
                assertTrue(Elo.newRating(rating, opponent, 1, ESTABLISHED) >= rating,
                        "winning lowered a rating at " + rating + " vs " + opponent);
                assertTrue(Elo.newRating(rating, opponent, 0, ESTABLISHED) <= rating,
                        "losing raised a rating at " + rating + " vs " + opponent);
            }
        }
    }
}
