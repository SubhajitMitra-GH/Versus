package com.versus.user.web;

import com.versus.user.domain.AccountRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    private final JdbcClient db;

    public HealthController(JdbcClient db, AccountRepository accounts) {
        this.db = db;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Long count = db.sql("SELECT count(*) FROM accounts").query(Long.class).single();
        return Map.of("status", "UP", "accounts", count);
    }
}
