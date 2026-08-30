package com.versus.user.web;

import com.versus.user.AccountService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Service-to-service endpoints. duel-service calls this when a duel ends.
 *
 * <p>Guarded by a shared key rather than a player's token, because there is no player
 * behind the call — duel-service is reporting a fact about a finished match, and no
 * player should ever be able to move their own rating by calling this directly.
 *
 * <p>This is deliberately simple, not sophisticated. In a real deployment the stronger
 * protection is that this port is not reachable from the internet at all; the key is the
 * second lock, not the only one.
 */
@RestController
@RequestMapping("/internal")
public class InternalController {

    private final AccountService accounts;
    private final String apiKey;

    public InternalController(AccountService accounts,
                             @Value("${versus.internal.api-key}") String apiKey) {
        this.accounts = accounts;
        this.apiKey = apiKey;
    }

    public record DuelResult(long duelId, @NotBlank String winner, @NotBlank String loser) {
    }

    @PostMapping("/ratings/duel")
    public ResponseEntity<?> duelFinished(@RequestHeader(value = "X-Internal-Key", required = false) String key,
                                          @RequestBody DuelResult result) {
        if (!matches(key)) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
        }
        return ResponseEntity.ok(
                accounts.applyDuelResult(result.duelId(), result.winner(), result.loser()));
    }

    /**
     * Constant-time comparison. A normal String.equals returns as soon as two characters
     * differ, and that timing difference is enough to recover a secret one character at a
     * time. Rare in practice over a network, cheap to avoid.
     */
    private boolean matches(String provided) {
        if (provided == null) {
            return false;
        }
        return MessageDigest.isEqual(provided.getBytes(StandardCharsets.UTF_8),
                apiKey.getBytes(StandardCharsets.UTF_8));
    }
}
