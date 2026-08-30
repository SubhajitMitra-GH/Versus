package com.versus.judge.domain;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

@Repository
public class ProblemRepository {

    private final JdbcClient db;

    public ProblemRepository(JdbcClient db) {
        this.db = db;
    }

    public Optional<Problem> findBySlug(String slug) {
        return db.sql("SELECT * FROM problems WHERE slug = :slug")
                .param("slug", slug)
                .query(ProblemRepository::mapProblem)
                .optional();
    }

    /** Easiest and shortest first — the top of this list is the best duel material. */
    public List<Problem> findEasiest(int limit) {
        return db.sql("SELECT * FROM problems ORDER BY rating, description_chars LIMIT :limit")
                .param("limit", limit)
                .query(ProblemRepository::mapProblem)
                .list();
    }

    /** One problem at random within a rating band — how a duel picks what to play. */
    public Optional<Problem> findRandom(int minRating, int maxRating) {
        return db.sql("""
                        SELECT * FROM problems
                        WHERE rating BETWEEN :min AND :max
                        ORDER BY random() LIMIT 1
                        """)
                .param("min", minRating)
                .param("max", maxRating)
                .query(ProblemRepository::mapProblem)
                .optional();
    }

    public List<TestCase> findTestCases(long problemId, TestCase.Kind kind, int limit) {
        return db.sql("""
                        SELECT id, kind, ordinal, input, expected_output
                        FROM test_cases
                        WHERE problem_id = :problemId AND kind = :kind
                        ORDER BY ordinal
                        LIMIT :limit
                        """)
                .param("problemId", problemId)
                .param("kind", kind.name())
                .param("limit", limit)
                .query((rs, n) -> new TestCase(
                        rs.getLong("id"),
                        TestCase.Kind.valueOf(rs.getString("kind")),
                        rs.getInt("ordinal"),
                        rs.getString("input"),
                        rs.getString("expected_output")))
                .list();
    }

    public long count() {
        return db.sql("SELECT count(*) FROM problems").query(Long.class).single();
    }

    static Problem mapProblem(ResultSet rs, int rowNum) throws SQLException {
        Array tags = rs.getArray("tags");
        return new Problem(
                rs.getLong("id"),
                rs.getString("slug"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("difficulty"),
                rs.getInt("rating"),
                tags == null ? List.of() : List.of((String[]) tags.getArray()),
                Problem.IoStyle.valueOf(rs.getString("io_style")),
                rs.getBigDecimal("time_limit_seconds"),
                rs.getInt("memory_limit_kb"),
                rs.getInt("description_chars"),
                rs.getString("source_origin"),
                rs.getString("source_url"),
                rs.getString("source_license"));
    }

    static BigDecimal seconds(double value) {
        return BigDecimal.valueOf(value);
    }
}
