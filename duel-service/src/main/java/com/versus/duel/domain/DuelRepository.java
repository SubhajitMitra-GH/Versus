package com.versus.duel.domain;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class DuelRepository {

    private final JdbcClient db;

    public DuelRepository(JdbcClient db) {
        this.db = db;
    }

    public long create(String problemSlug, String playerA, String playerB) {
        return db.sql("""
                        INSERT INTO duels (problem_slug, player_a, player_b)
                        VALUES (:slug, :a, :b) RETURNING id
                        """)
                .param("slug", problemSlug).param("a", playerA).param("b", playerB)
                .query(Long.class).single();
    }

    public void finish(long duelId, String winner, Duel.EndReason reason) {
        db.sql("""
                        UPDATE duels SET winner = :winner, end_reason = :reason, ended_at = now()
                        WHERE id = :id AND ended_at IS NULL
                        """)
                .param("winner", winner).param("reason", reason.name()).param("id", duelId)
                .update();
    }

    public void recordAttempt(long duelId, String player, String verdict,
                              int testsPassed, int testsTotal, Long submissionId, int atMs) {
        db.sql("""
                        INSERT INTO duel_attempts (duel_id, player, verdict, tests_passed,
                                                   tests_total, submission_id, at_ms)
                        VALUES (:duelId, :player, :verdict, :passed, :total, :submissionId, :atMs)
                        """)
                .param("duelId", duelId).param("player", player).param("verdict", verdict)
                .param("passed", testsPassed).param("total", testsTotal)
                .param("submissionId", submissionId).param("atMs", atMs)
                .update();
    }

    /** Recent finished duels, for a history screen. */
    public List<Map<String, Object>> recent(int limit) {
        return db.sql("""
                        SELECT id, problem_slug, player_a, player_b, winner, end_reason,
                               started_at, ended_at,
                               EXTRACT(EPOCH FROM (ended_at - started_at))::int AS duration_seconds
                        FROM duels WHERE ended_at IS NOT NULL
                        ORDER BY started_at DESC LIMIT :limit
                        """)
                .param("limit", limit)
                .query()
                .listOfRows();
    }
}
