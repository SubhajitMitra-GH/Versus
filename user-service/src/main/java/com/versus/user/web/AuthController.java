package com.versus.user.web;

import com.versus.auth.TokenService;
import com.versus.user.AccountService;
import com.versus.user.domain.Account;
import com.versus.user.domain.AccountRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api")
public class AuthController {

    private final AccountService accountService;
    private final AccountRepository accounts;
    private final TokenService tokens;

    public AuthController(AccountService accountService, AccountRepository accounts, TokenService tokens) {
        this.accountService = accountService;
        this.accounts = accounts;
        this.tokens = tokens;
    }

    public record Register(
            @NotBlank @Size(min = 3, max = 20)
            // Letters, digits, underscore and dash only. Keeps usernames displayable and
            // stops lookalikes built from spaces or invisible characters.
            @Pattern(regexp = "[A-Za-z0-9_-]+",
                     message = "letters, numbers, underscore and dash only")
            String username,
            @NotBlank @Size(min = 8, max = 100, message = "at least 8 characters")
            String password) {
    }

    public record Login(@NotBlank String username, @NotBlank String password) {
    }

    @PostMapping("/auth/register")
    public ResponseEntity<?> register(@Valid @RequestBody Register request) {
        return accountService.register(request.username(), request.password())
                .<ResponseEntity<?>>map(token -> ResponseEntity.ok(Map.of(
                        "token", token, "username", request.username())))
                .orElseGet(() -> ResponseEntity.status(409)
                        .body(Map.of("error", "That username is taken")));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<?> login(@Valid @RequestBody Login request) {
        return accountService.login(request.username(), request.password())
                .<ResponseEntity<?>>map(token -> ResponseEntity.ok(Map.of(
                        "token", token, "username", request.username())))
                .orElseGet(() -> ResponseEntity.status(401)
                        .body(Map.of("error", "Wrong username or password")));
    }

    /** Who am I? Used by the UI to restore a session from a stored token. */
    @GetMapping("/users/me")
    public ResponseEntity<?> me(@RequestHeader(value = "Authorization", required = false) String header) {
        Optional<Account> account = bearer(header)
                .flatMap(tokens::verify)
                .flatMap(user -> accounts.find(user.id()));

        return account.<ResponseEntity<?>>map(a -> ResponseEntity.ok(profile(a)))
                .orElseGet(() -> ResponseEntity.status(401)
                        .body(Map.of("error", "Not signed in")));
    }

    @GetMapping("/users/leaderboard")
    public List<Map<String, Object>> leaderboard(@RequestParam(defaultValue = "20") int limit) {
        return accounts.leaderboard(Math.min(limit, 100)).stream().map(AuthController::profile).toList();
    }

    private static Map<String, Object> profile(Account a) {
        return Map.of(
                "username", a.username(),
                "rating", a.rating(),
                "duelsPlayed", a.duelsPlayed(),
                "duelsWon", a.duelsWon(),
                "winRate", Math.round(a.winRate() * 100));
    }

    static Optional<String> bearer(String header) {
        return header != null && header.startsWith("Bearer ")
                ? Optional.of(header.substring(7))
                : Optional.empty();
    }
}
