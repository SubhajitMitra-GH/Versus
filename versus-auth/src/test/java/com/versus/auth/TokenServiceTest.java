package com.versus.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The authentication boundary.
 *
 * <p>duel-service decides who you are from your token alone, with no call to
 * user-service. That makes this class the only thing standing between a player and
 * claiming to be someone else, so the interesting cases here are all the failures: what
 * happens when a token is edited, re-signed, expired or absent.
 */
class TokenServiceTest {

    // 32+ characters, which the constructor requires. Test-only; never a real secret.
    private static final String SECRET = "test-secret-that-is-long-enough-000000";
    private static final String OTHER_SECRET = "a-completely-different-secret-0000000000";

    private final TokenService tokens = new TokenService(SECRET, Duration.ofHours(24));

    @Test
    @DisplayName("a token issued here verifies back to the same player")
    void roundTrip() {
        String token = tokens.issue(42L, "alice");

        Optional<TokenService.AuthenticatedUser> user = tokens.verify(token);

        assertTrue(user.isPresent(), "a freshly issued token should verify");
        assertEquals(42L, user.get().id());
        assertEquals("alice", user.get().username());
    }

    @Test
    @DisplayName("editing the username inside a token invalidates it")
    void tamperedUsernameIsRejected() {
        // The realistic attack: a player reads their own token, sees that it plainly
        // says "alice", rewrites it to say "admin" and sends it back. A JWT payload is
        // only base64 — it is readable by design. The signature is what stops this.
        String token = tokens.issue(42L, "alice");
        String forged = rewritePayload(token, p -> p.replace("\"alice\"", "\"admin\""));

        assertTrue(tokens.verify(forged).isEmpty(),
                "a token whose payload was edited must not verify");
    }

    @Test
    @DisplayName("a token signed with a different secret is rejected")
    void wrongSecretIsRejected() {
        // An attacker who does not hold our secret can still mint a perfectly well-formed
        // token. It must fail here, which is the entire reason the secret has to stay out
        // of the repository.
        TokenService attacker = new TokenService(OTHER_SECRET, Duration.ofHours(24));
        String forged = attacker.issue(42L, "alice");

        assertTrue(tokens.verify(forged).isEmpty(),
                "a token signed with another secret must not verify");
    }

    @Test
    @DisplayName("an expired token is rejected")
    void expiredTokenIsRejected() {
        // A negative lifetime issues a token that expired five minutes ago.
        TokenService alreadyExpired = new TokenService(SECRET, Duration.ofMinutes(-5));
        String stale = alreadyExpired.issue(42L, "alice");

        assertTrue(tokens.verify(stale).isEmpty(), "an expired token must not verify");
    }

    @Test
    @DisplayName("missing or malformed tokens are rejected without throwing")
    void rubbishIsRejectedQuietly() {
        // These arrive constantly in normal operation — a logged-out visitor, a stale
        // browser tab. They must read as "not signed in", never as a crash.
        for (String bad : new String[] {
                null, "", "   ", "not-a-token", "a.b.c",
                "Bearer " + tokens.issue(1L, "alice")  // the prefix must be stripped first
        }) {
            assertTrue(tokens.verify(bad).isEmpty(), "should have rejected: " + bad);
        }
    }

    @Test
    @DisplayName("a secret shorter than 32 characters is refused at construction")
    void shortSecretIsRefused() {
        // HMAC-SHA256 needs 256 bits. Accepting less would be a silent downgrade, so the
        // failure has to happen loudly at startup rather than quietly at runtime.
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> new TokenService("too-short", Duration.ofHours(1)));

        assertTrue(thrown.getMessage().contains("32"),
                "the message should say what the requirement is: " + thrown.getMessage());
    }

    /** Rewrites a JWT's payload without re-signing it, the way a forger would. */
    private static String rewritePayload(String token, java.util.function.UnaryOperator<String> edit) {
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String rewritten = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(edit.apply(payload).getBytes(StandardCharsets.UTF_8));
        return parts[0] + "." + rewritten + "." + parts[2];
    }
}
