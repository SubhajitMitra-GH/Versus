package com.versus.duel;

import com.versus.auth.SecretGuard;
import com.versus.auth.TokenService;
import org.springframework.core.env.Environment;
import com.versus.duel.net.DuelWebSocketHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@SpringBootApplication
public class DuelServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DuelServiceApplication.class, args);
    }

    /**
     * Verifies tokens issued by user-service. The lifetime is irrelevant here — this
     * service only ever reads tokens, never mints them.
     */
    @Bean
    SecretGuardCheck secretGuardCheck(Environment env,
                                      @Value("${versus.auth.jwt-secret}") String jwt,
                                      @Value("${versus.user.internal-api-key}") String internal) {
        SecretGuard.verify(env.matchesProfiles("prod"), java.util.List.of(
                new SecretGuard.NamedSecret("JWT_SECRET", jwt, 32),
                new SecretGuard.NamedSecret("INTERNAL_API_KEY", internal, 16)));
        return new SecretGuardCheck();
    }

    static class SecretGuardCheck {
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
