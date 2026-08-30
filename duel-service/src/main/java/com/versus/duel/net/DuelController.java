package com.versus.duel.net;

import com.versus.duel.DuelService;
import com.versus.duel.domain.DuelRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Read-only views. The duel itself happens over the WebSocket, not here. */
@RestController
public class DuelController {

    private final DuelService duels;
    private final DuelRepository repository;

    public DuelController(DuelService duels, DuelRepository repository) {
        this.duels = duels;
        this.repository = repository;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "UP", "duels", duels.status());
    }

    @GetMapping("/api/duels/recent")
    public List<Map<String, Object>> recent(@RequestParam(defaultValue = "20") int limit) {
        return repository.recent(Math.min(limit, 100));
    }
}
