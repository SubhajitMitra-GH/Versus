package com.versus.user;

import com.versus.auth.SecretGuard;
import com.versus.auth.TokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;

@SpringBootApplication
public class UserServiceApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(UserServiceApplication.class);
        app.addListeners(secretGuardCheck());
        app.run(args);
    }

    /**
     * Fails the boot rather than the deployment.
     *
     * <p>This deliberately is NOT a bean. As a bean it ran in whatever order Spring
     * chose, which put it behind Flyway — so on a machine with no database reachable
     * the app died on the connection and this check never ran at all. A guard that
     * only fires when the database happens to be up is not a guard.
     *
     * <p>ApplicationEnvironmentPreparedEvent is the first moment the config files and
     * environment variables have been read but no bean exists yet. Nothing can be
     * ordered ahead of it.
     */
    static ApplicationListener<ApplicationEnvironmentPreparedEvent> secretGuardCheck() {
        return event -> {
            var env = event.getEnvironment();
            SecretGuard.verify(env.matchesProfiles("prod"), java.util.List.of(
                    new SecretGuard.NamedSecret(
                            "JWT_SECRET", env.getProperty("versus.auth.jwt-secret"), 32),
                    new SecretGuard.NamedSecret(
                            "INTERNAL_API_KEY", env.getProperty("versus.internal.api-key"), 16)));
        };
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
