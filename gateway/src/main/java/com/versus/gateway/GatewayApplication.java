package com.versus.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The single front door.
 *
 * <p>Without this, a browser has to know that accounts live on 8083, problems on 8081 and
 * duels on 8082 — three origins, three sets of CORS rules, and three things to change the
 * moment anything moves. With it, everything is one address and the routing table below is
 * the only place that knows where each service actually is.
 *
 * <p>It is also the natural home for the things that should apply to every request
 * regardless of which service answers it: rate limiting, TLS termination, request logging.
 * None of those are configured yet.
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
