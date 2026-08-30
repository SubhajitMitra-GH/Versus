package com.versus.judge.web;

import com.versus.judge.domain.Problem;
import com.versus.judge.domain.ProblemRepository;
import com.versus.judge.domain.TestCase;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/problems")
public class ProblemController {

    private final ProblemRepository problems;

    public ProblemController(ProblemRepository problems) {
        this.problems = problems;
    }

    /** The list a duel picks from — easiest and shortest first. */
    @GetMapping
    public Map<String, Object> list(@RequestParam(defaultValue = "20") int limit) {
        List<Problem> found = problems.findEasiest(Math.min(limit, 100));
        return Map.of("count", problems.count(), "problems", found.stream().map(Summary::of).toList());
    }

    /** One problem, with its public tests. Private tests are deliberately never served. */
    @GetMapping("/{slug}")
    public ResponseEntity<?> get(@PathVariable String slug) {
        return problems.findBySlug(slug)
                .<ResponseEntity<?>>map(problem -> ResponseEntity.ok(Map.of(
                        "problem", problem,
                        "examples", problems.findTestCases(
                                problem.id(), TestCase.Kind.PUBLIC, Integer.MAX_VALUE))))
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(Map.of("error", "No problem with slug '" + slug + "'")));
    }

    /** What a duel calls to choose what the two players will race on. */
    @GetMapping("/random")
    public ResponseEntity<?> random(@RequestParam(defaultValue = "800") int minRating,
                                    @RequestParam(defaultValue = "1000") int maxRating) {
        return problems.findRandom(minRating, maxRating)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(Map.of("error", "No problem rated between "
                                + minRating + " and " + maxRating)));
    }

    /** Slimmed-down view for lists — the full statement would make the payload huge. */
    private record Summary(String slug, String title, int rating, List<String> tags,
                           int descriptionChars) {
        static Summary of(Problem p) {
            return new Summary(p.slug(), p.title(), p.rating(), p.tags(), p.descriptionChars());
        }
    }
}
