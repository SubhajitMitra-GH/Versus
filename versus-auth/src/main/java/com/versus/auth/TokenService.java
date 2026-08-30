package com.versus.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

/**
 * Issues and verifies the tokens that prove who a player is.
 *
 * <p>Shared by user-service (which issues them at login) and every service that needs to
 * trust a caller. The point of a signed token is that verifying it needs no network call:
 * duel-service can confirm "this really is alice" from the token alone, without asking
 * user-service on every WebSocket connection.
 *
 * <p>The signature is what makes that safe. Only a holder of the secret can produce a
 * valid token, so a player cannot edit theirs to say a different username — the signature
 * stops matching and verification fails.
 */
public class TokenService {

    private final SecretKey key;
    private final Duration lifetime;

    public TokenService(String secret, Duration lifetime) {
        // HMAC-SHA256 needs at least 256 bits of key. A short secret is a silent
        // downgrade in security, so refuse it loudly instead.
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalArgumentException(
                    "JWT secret must be at least 32 characters; got " + bytes.length);
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.lifetime = lifetime;
    }

    public String issue(long userId, String username) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)))
                .signWith(key)
                .compact();
    }

    /**
     * @return the player the token belongs to, or empty if it is missing, tampered with,
     *         expired, or signed with a different secret. Callers treat empty as
     *         "not logged in" — never as an error to explain in detail, since telling an
     *         attacker exactly why their token failed is free information.
     */
    public Optional<AuthenticatedUser> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            return Optional.of(new AuthenticatedUser(
                    Long.parseLong(claims.getSubject()),
                    claims.get("username", String.class)));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Who the caller is, once their token has been verified. */
    public record AuthenticatedUser(long id, String username) {
    }
}
