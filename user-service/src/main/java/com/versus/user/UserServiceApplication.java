package com.versus.user;

import com.versus.auth.SecretGuard;
import com.versus.auth.TokenService;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;

@SpringBootApplication
public class UserServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(UserServiceApplication.class, args);
    }

    /**
     * Fails the boot rather than the deployment. Runs before anything serves traffic.
     */
    @Bean
    SecretGuardCheck secretGuardCheck(Environment env,
                                      @Value("${versus.auth.jwt-secret}") String jwt,
                                      @Value("${versus.internal.api-key}") String internal) {
        SecretGuard.verify(env.matchesProfiles("prod"), java.util.List.of(
                new SecretGuard.NamedSecret("JWT_SECRET", jwt, 32),
                new SecretGuard.NamedSecret("INTERNAL_API_KEY", internal, 16)));
        return new SecretGuardCheck();
    }

    /** Marker bean; exists only so the check above runs at startup. */
    static class SecretGuardCheck {
    }

    @Bean
    TokenService tokenService(@Value("${versus.auth.jwt-secret}") String secret,
                              @Value("${versus.auth.token-hours}") int hours) {
        return new TokenService(secret, Duration.ofHours(hours));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        // Cost 10 ≈ 60ms per hash: slow enough to make offline cracking expensive, fast
        // enough that logging in still feels instant.
        return new BCryptPasswordEncoder(10);
    }
}
