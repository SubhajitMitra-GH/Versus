package com.versus.gateway;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;

@Configuration
public class RateLimitConfig {

    /**
     * Rate-limits per client IP.
     *
     * <p>Behind a proxy the real client address arrives in X-Forwarded-For, which Spring
     * has already parsed into the remote address because
     * {@code server.forward-headers-strategy=framework} is set. Without that, every
     * request looks like it came from the proxy and one busy user throttles everybody.
     *
     * <p>IP is a blunt key — a shared office or campus NAT looks like one very fast user.
     * It is the right default until there is a signed-in identity to key on, and the
     * limit is set high enough that ordinary play never reaches it.
     */
    @Bean
    KeyResolver clientIpKeyResolver() {
        return (ServerWebExchange exchange) -> {
            InetSocketAddress address = exchange.getRequest().getRemoteAddress();
            if (address == null) {
                return Mono.just("unknown");
            }
            // Behind a reverse proxy, forward-headers-strategy makes Spring rebuild the
            // remote address from X-Forwarded-For as an UNRESOLVED InetSocketAddress:
            // only the host string is set and getAddress() returns null. Calling
            // getHostAddress() on it threw a NullPointerException on every request the
            // moment Caddy was put in front, which is exactly when it mattered.
            InetAddress resolved = address.getAddress();
            String key = resolved != null ? resolved.getHostAddress() : address.getHostString();
            return Mono.just(key == null || key.isBlank() ? "unknown" : key);
        };
    }
}
