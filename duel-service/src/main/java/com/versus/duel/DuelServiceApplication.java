package com.versus.duel;

import com.versus.auth.SecretGuard;
import com.versus.auth.TokenService;
import com.versus.duel.net.DuelWebSocketHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@SpringBootApplication
@EnableScheduling // without this, @Scheduled methods are silently never called
public class DuelServiceApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(DuelServiceApplication.class);
        app.addListeners(secretGuardCheck());
        app.run(args);
    }

    /**
     * Fails the boot rather than the deployment.
     *
     * <p>Deliberately not a bean: as a bean it ran in whatever order Spring chose,
     * which put it behind Flyway, so with no database reachable the app died on the
     * connection and this never ran. ApplicationEnvironmentPreparedEvent is the first
     * moment config has been read and no bean exists yet.
     */
    static ApplicationListener<ApplicationEnvironmentPreparedEvent> secretGuardCheck() {
        return event -> {
            var env = event.getEnvironment();
            SecretGuard.verify(env.matchesProfiles("prod"), java.util.List.of(
                    new SecretGuard.NamedSecret(
                            "JWT_SECRET", env.getProperty("versus.auth.jwt-secret"), 32),
                    new SecretGuard.NamedSecret(
                            "INTERNAL_API_KEY", env.getProperty("versus.user.internal-api-key"), 16)));
        };
    }

    @Bean
    TokenService tokenService(@Value("${versus.auth.jwt-secret}") String secret) {
        return new TokenService(secret, java.time.Duration.ofHours(24));
    }

    @Configuration
    @EnableWebSocket
    static class WebSocketConfig implements WebSocketConfigurer {

        private final DuelWebSocketHandler handler;
        private final String[] allowedOrigins;

        WebSocketConfig(DuelWebSocketHandler handler,
                        @Value("${versus.cors.origins}") String origins) {
            this.handler = handler;
            this.allowedOrigins = origins.split(",");
        }

        @Override
        public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
            // Defaults to "*" for local development. In production this is the real
            // origin, so another site cannot open a socket as one of your signed-in users.
            registry.addHandler(handler, "/ws/duel").setAllowedOriginPatterns(allowedOrigins);
        }
    }
}
