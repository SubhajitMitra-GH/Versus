package com.versus.judge.web;

import com.versus.judge.SubmissionService;
import com.versus.judge.domain.SubmissionRequest;
import com.versus.judge.domain.SubmissionResult;
import com.versus.judge0.Judge0Client;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/submissions")
public class SubmissionController {

    private final SubmissionService submissions;

    public SubmissionController(SubmissionService submissions) {
        this.submissions = submissions;
    }

    @PostMapping
    public SubmissionResult submit(@Valid @RequestBody SubmissionRequest request) {
        return submissions.judge(request);
    }

    @ExceptionHandler(SubmissionService.ProblemNotFoundException.class)
    ResponseEntity<?> notFound(SubmissionService.ProblemNotFoundException e) {
        return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
    }

    /**
     * Judge0 being down is our problem, not the player's — 502, and never a verdict that
     * would count against them in a duel.
     */
    @ExceptionHandler(Judge0Client.Judge0Exception.class)
    ResponseEntity<?> judgeDown(Judge0Client.Judge0Exception e) {
        return ResponseEntity.status(502).body(Map.of(
                "error", "The judge is unavailable — this submission was not counted.",
                "detail", e.getMessage()));
    }
}
