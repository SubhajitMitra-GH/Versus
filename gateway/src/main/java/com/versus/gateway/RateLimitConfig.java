package com.versus.gateway;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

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
            return Mono.just(address == null ? "unknown" : address.getAddress().getHostAddress());
        };
    }
}
