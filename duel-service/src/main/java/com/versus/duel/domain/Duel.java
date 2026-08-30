package com.versus.duel.domain;

import java.time.Instant;

/**
 * One match between two players.
 *
 * <p>State lives in memory while the duel is running — a duel is short-lived and every
 * message is a live push, so writing each transition to Postgres would add latency to the
 * one thing that must feel instant. The database records the outcome and every attempt,
 * which is what history and ratings need.
 */
public class Duel {

    public enum State {
        /** Both players connected, problem chosen, race is on. */
        IN_PROGRESS,
        /** Someone solved it, someone left, or it ran out of time. */
        FINISHED
    }

    public enum EndReason {
        /** Someone got a correct answer first. */
        SOLVED,
        /** The other player disconnected mid-duel. */
        FORFEIT,
        /** Both gone, or the clock ran out, with no winner. */
        ABANDONED
    }

    private final long id;
    private final String problemSlug;
    private final String playerA;
    private final String playerB;
    private final Instant startedAt = Instant.now();

    private volatile State state = State.IN_PROGRESS;
    private volatile String winner;
    private volatile EndReason endReason;

    public Duel(long id, String problemSlug, String playerA, String playerB) {
        this.id = id;
        this.problemSlug = problemSlug;
        this.playerA = playerA;
        this.playerB = playerB;
    }

    public long id() {
        return id;
    }

    public String problemSlug() {
        return problemSlug;
    }

    public String playerA() {
        return playerA;
    }

    public String playerB() {
        return playerB;
    }

    public State state() {
        return state;
    }

    public String winner() {
        return winner;
    }

    public EndReason endReason() {
        return endReason;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public int elapsedMs() {
        return (int) (Instant.now().toEpochMilli() - startedAt.toEpochMilli());
    }

    public String opponentOf(String player) {
        return playerA.equals(player) ? playerB : playerA;
    }

    public boolean isPlayer(String player) {
        return playerA.equals(player) || playerB.equals(player);
    }

    /**
     * Ends the duel, once.
     *
     * <p>Synchronized and idempotent because two players can finish within milliseconds of
     * each other on separate threads — without this, both could be told they won.
     *
     * @return true if this call is the one that ended it
     */
    public synchronized boolean finish(String winner, EndReason reason) {
        if (state == State.FINISHED) {
            return false;
        }
        this.winner = winner;
        this.endReason = reason;
        this.state = State.FINISHED;
        return true;
    }
}
