package com.versus.judge.web;

import com.versus.judge.domain.ProblemRepository;
import com.versus.judge0.Judge0Client;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    private final Judge0Client judge0;
    private final ProblemRepository problems;

    public HealthController(Judge0Client judge0, ProblemRepository problems) {
        this.judge0 = judge0;
        this.problems = problems;
    }

    /** Checks the two things that actually break: the judge and the problem set. */
    @GetMapping("/health")
    public Map<String, Object> health() {
        boolean judgeUp = judge0.isHealthy();
        long problemCount = problems.count();
        return Map.of(
                "status", judgeUp && problemCount > 0 ? "UP" : "DEGRADED",
                "judge0", judgeUp ? "UP" : "UNREACHABLE",
                "problems", problemCount);
    }
}
