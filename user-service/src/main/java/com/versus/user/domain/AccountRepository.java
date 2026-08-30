package com.versus.user.domain;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class AccountRepository {

    private final JdbcClient db;

    public AccountRepository(JdbcClient db) {
        this.db = db;
    }

    public Optional<Long> create(String username, String passwordHash) {
        return db.sql("""
                        INSERT INTO accounts (username, username_lower, password_hash)
                        VALUES (:username, lower(:username), :hash)
                        ON CONFLICT (username_lower) DO NOTHING
                        RETURNING id
                        """)
                .param("username", username).param("hash", passwordHash)
                .query(Long.class).optional();
    }

    /** Username plus hash, for the login check only. */
    public Optional<Credentials> findCredentials(String username) {
        return db.sql("SELECT id, username, password_hash FROM accounts WHERE username_lower = lower(:u)")
                .param("u", username)
                .query((rs, n) -> new Credentials(
                        rs.getLong("id"), rs.getString("username"), rs.getString("password_hash")))
                .optional();
    }

    public Optional<Account> find(long id) {
        return db.sql("SELECT id, username, rating, duels_played, duels_won FROM accounts WHERE id = :id")
                .param("id", id).query(AccountRepository::map).optional();
    }

    public Optional<Account> findByUsername(String username) {
        return db.sql("""
                        SELECT id, username, rating, duels_played, duels_won
                        FROM accounts WHERE username_lower = lower(:u)
                        """)
                .param("u", username).query(AccountRepository::map).optional();
    }

    public List<Account> leaderboard(int limit) {
        return db.sql("""
                        SELECT id, username, rating, duels_played, duels_won FROM accounts
                        WHERE duels_played > 0
                        ORDER BY rating DESC, duels_played DESC LIMIT :limit
                        """)
                .param("limit", limit).query(AccountRepository::map).list();
    }

    public void applyRating(long accountId, int newRating, boolean won) {
        db.sql("""
                        UPDATE accounts
                        SET rating = :rating,
                            duels_played = duels_played + 1,
                            duels_won = duels_won + CASE WHEN :won THEN 1 ELSE 0 END,
                            last_seen_at = now()
                        WHERE id = :id
                        """)
                .param("rating", newRating).param("won", won).param("id", accountId)
                .update();
    }

    public void recordRatingChange(long accountId, long duelId, String opponent,
                                   boolean won, int before, int after) {
        db.sql("""
                        INSERT INTO rating_changes (account_id, duel_id, opponent, won,
                                                    rating_before, rating_after)
                        VALUES (:id, :duelId, :opponent, :won, :before, :after)
                        """)
                .param("id", accountId).param("duelId", duelId).param("opponent", opponent)
                .param("won", won).param("before", before).param("after", after)
                .update();
    }

    private static Account map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new Account(rs.getLong("id"), rs.getString("username"),
                rs.getInt("rating"), rs.getInt("duels_played"), rs.getInt("duels_won"));
    }

    /** Only ever used inside the login check. */
    public record Credentials(long id, String username, String passwordHash) {
    }
}
