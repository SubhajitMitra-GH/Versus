package com.versus.user;

import com.versus.auth.TokenService;
import com.versus.user.domain.Account;
import com.versus.user.domain.AccountRepository;
import com.versus.user.domain.Elo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;

@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final TokenService tokens;

    public AccountService(AccountRepository accounts, PasswordEncoder passwords, TokenService tokens) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
    }

    public Optional<String> register(String username, String password) {
        return accounts.create(username, passwords.encode(password))
                .map(id -> tokens.issue(id, username));
    }

    /**
     * Checks a login.
     *
     * <p>The same empty result covers both "no such user" and "wrong password". Telling
     * them apart lets an attacker enumerate which usernames exist, for no benefit to an
     * honest user who mistyped either field.
     */
    public Optional<String> login(String username, String password) {
        return accounts.findCredentials(username)
                .filter(credentials -> passwords.matches(password, credentials.passwordHash()))
                .map(credentials -> tokens.issue(credentials.id(), credentials.username()));
    }

    private static String signed(int delta) {
        return (delta >= 0 ? "+" : "") + delta;
    }

    /**
     * Applies a duel result to both players' ratings.
     *
     * <p>Both ratings are read before either is written. Updating the winner first and
     * then computing the loser's change against the winner's *new* rating would quietly
     * make the maths asymmetric — the two changes would no longer cancel out.
     */
    @Transactional
    public Map<String, Object> applyDuelResult(long duelId, String winnerName, String loserName) {
        Account winner = accounts.findByUsername(winnerName).orElse(null);
        Account loser = accounts.findByUsername(loserName).orElse(null);

        if (winner == null || loser == null) {
            // Guest players have no account. The duel still happened and is recorded by
            // duel-service; there is simply no rating to move.
            log.info("Skipping rating for duel {}: {} unknown",
                    duelId, winner == null ? winnerName : loserName);
            return Map.of("rated", false, "reason", "one or both players have no account");
        }

        int winnerAfter = Elo.newRating(winner.rating(), loser.rating(), 1.0, winner.duelsPlayed());
        int loserAfter = Elo.newRating(loser.rating(), winner.rating(), 0.0, loser.duelsPlayed());

        accounts.applyRating(winner.id(), winnerAfter, true);
        accounts.applyRating(loser.id(), loserAfter, false);
        accounts.recordRatingChange(winner.id(), duelId, loser.username(), true,
                winner.rating(), winnerAfter);
        accounts.recordRatingChange(loser.id(), duelId, winner.username(), false,
                loser.rating(), loserAfter);

        log.info("Duel {}: {} {}->{} ({}), {} {}->{} ({})",
                duelId,
                winner.username(), winner.rating(), winnerAfter, signed(winnerAfter - winner.rating()),
                loser.username(), loser.rating(), loserAfter, signed(loserAfter - loser.rating()));

        return Map.of("rated", true,
                "winner", Map.of("username", winner.username(), "before", winner.rating(),
                        "after", winnerAfter, "change", winnerAfter - winner.rating()),
                "loser", Map.of("username", loser.username(), "before", loser.rating(),
                        "after", loserAfter, "change", loserAfter - loser.rating()));
    }
}
