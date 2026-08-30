package com.versus.judge;

import com.versus.judge.domain.Problem;
import com.versus.judge.domain.ProblemRepository;
import com.versus.judge.domain.SubmissionRequest;
import com.versus.judge.domain.SubmissionResult;
import com.versus.judge.domain.TestCase;
import com.versus.judge0.ExecutionLimits;
import com.versus.judge0.ExecutionResult;
import com.versus.judge0.Judge0Client;
import com.versus.judge0.Verdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Judges a submission: run the player's code against the problem's tests, decide a
 * verdict, record it.
 *
 * <p>The design here is dominated by one measured fact: <b>Judge0 costs roughly 350ms
 * per test case</b> no matter how trivial the program is, because it builds a fresh
 * sandbox each time. The player's actual code runs in ~25ms. So the number of tests we
 * run is a latency budget, not a quality dial, and three things follow from that:
 *
 * <ol>
 *   <li><b>Public tests first, on their own.</b> Three tests come back in under a
 *       second, so a player who got the examples wrong learns immediately instead of
 *       waiting for the full hidden suite.</li>
 *   <li><b>Stop at the first failure.</b> Wrong answers usually fail early, so a
 *       rejection returns fast. A correct submission still has to run everything —
 *       and those are the ones that decide a duel.</li>
 *   <li><b>Cap the hidden tests.</b> All the imported tests stay on disk; the duel
 *       runs the first N. Tunable in config without re-importing.</li>
 * </ol>
 */
@Service
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);

    /** Enough to show a compiler error or the top of a stack trace, not a whole dump. */
    private static final int MAX_FAILURE_MESSAGE = 2_000;

    private final Judge0Client judge0;
    private final ProblemRepository problems;
    private final JdbcClient db;
    private final WrappedRunner wrappedRunner;
    private final int maxPrivateTests;
    private final boolean stopOnFirstFailure;
    private final boolean useWrapper;

    public SubmissionService(Judge0Client judge0,
                             ProblemRepository problems,
                             JdbcClient db,
                             WrappedRunner wrappedRunner,
                             @Value("${versus.judging.max-private-tests}") int maxPrivateTests,
                             @Value("${versus.judging.stop-on-first-failure}") boolean stopOnFirstFailure,
                             @Value("${versus.judging.use-wrapper}") boolean useWrapper) {
        this.judge0 = judge0;
        this.problems = problems;
        this.db = db;
        this.wrappedRunner = wrappedRunner;
        this.maxPrivateTests = maxPrivateTests;
        this.stopOnFirstFailure = stopOnFirstFailure;
        this.useWrapper = useWrapper;
    }

    public SubmissionResult judge(SubmissionRequest request) {
        long started = System.currentTimeMillis();

        Problem problem = problems.findBySlug(request.problemSlug())
                .orElseThrow(() -> new ProblemNotFoundException(request.problemSlug()));

        List<TestCase> publicTests =
                problems.findTestCases(problem.id(), TestCase.Kind.PUBLIC, Integer.MAX_VALUE);
        List<TestCase> privateTests =
                problems.findTestCases(problem.id(), TestCase.Kind.PRIVATE, maxPrivateTests);

        int total = publicTests.size() + privateTests.size();
        ExecutionLimits limits = new ExecutionLimits(
                problem.timeLimitSeconds().doubleValue(),
                // Wall clock gets headroom over CPU time so a program that blocks or
                // sleeps is still caught, without failing an honest CPU-bound solution.
                problem.timeLimitSeconds().doubleValue() * 2 + 1,
                problem.memoryLimitKb());

        Outcome outcome = new Outcome(total);

        if (useWrapper && wrappedRunner.supports(request.language())) {
            // One sandbox for everything. The wrapper already stops at the first failure,
            // so there is no reason to split public and private into separate waves —
            // splitting would just pay the sandbox cost twice.
            List<TestCase> all = new ArrayList<>(publicTests);
            all.addAll(privateTests);
            runWrapped(request, all, limits, outcome);
        } else {
            // One Judge0 submission per test. Correct, and slow: the sandbox (and, for
            // compiled languages, the compile) is paid for every single test.
            runWave(request, publicTests, limits, outcome);
            if (outcome.verdict == null || outcome.verdict == Verdict.ACCEPTED) {
                runWave(request, privateTests, limits, outcome);
            }
        }

        Verdict verdict = outcome.verdict == null ? Verdict.ACCEPTED : outcome.verdict;
        long elapsed = System.currentTimeMillis() - started;

        Long id = save(request, problem, verdict, outcome, elapsed);

        log.info("{} submitted {} to {} -> {} ({}/{} tests, {}ms)",
                request.player(), request.language(), problem.slug(),
                verdict, outcome.passed, total, elapsed);

        return new SubmissionResult(id, problem.slug(), verdict,
                outcome.passed, total, outcome.maxRuntimeMs, outcome.maxMemoryKb,
                outcome.failureMessage, elapsed);
    }

    /**
     * Runs every test in a single sandbox via {@link WrappedRunner}.
     *
     * <p>The wrapper returns what each program printed but does not decide whether it was
     * right — that comparison happens here, where the player's code cannot reach it.
     */
    private void runWrapped(SubmissionRequest request,
                            List<TestCase> tests,
                            ExecutionLimits limits,
                            Outcome outcome) {

        List<WrappedRunner.TestOutcome> outcomes =
                wrappedRunner.run(request.language(), request.sourceCode(), tests, limits);

        for (int i = 0; i < outcomes.size(); i++) {
            WrappedRunner.TestOutcome test = outcomes.get(i);

            if (test.ms() != null) {
                outcome.maxRuntimeMs = Math.max(
                        outcome.maxRuntimeMs == null ? 0 : outcome.maxRuntimeMs, test.ms());
            }

            if (!test.ran()) {
                outcome.verdict = test.verdict();
                outcome.failureMessage = truncate(test.stderr());
                return;
            }

            // The authoritative check. The wrapper only ever saw a hash of this.
            String expected = WrappedRunner.normalise(tests.get(i).expectedOutput());
            if (!WrappedRunner.normalise(test.stdout()).equals(expected)) {
                outcome.verdict = Verdict.WRONG_ANSWER;
                outcome.failureMessage = "Wrong answer on test " + (i + 1);
                return;
            }
            outcome.passed++;
        }

        // Fewer results than tests, with nothing marked failed, means the wrapper stopped
        // without telling us why. Never let that read as a pass.
        if (outcome.passed < tests.size() && outcome.verdict == null) {
            outcome.verdict = Verdict.INTERNAL_ERROR;
            outcome.failureMessage = "Judge harness returned an incomplete report";
        }
    }

    /** Runs one group of tests, updating the running outcome. */
    private void runWave(SubmissionRequest request,
                         List<TestCase> tests,
                         ExecutionLimits limits,
                         Outcome outcome) {
        if (tests.isEmpty() || (outcome.verdict != null && outcome.verdict != Verdict.ACCEPTED)) {
            return;
        }

        List<com.versus.judge0.TestCase> payload = tests.stream()
                .map(t -> new com.versus.judge0.TestCase(t.input(), t.expectedOutput()))
                .toList();

        List<ExecutionResult> results =
                judge0.runBatch(request.language(), request.sourceCode(), payload, limits);

        for (ExecutionResult result : results) {
            if (result.timeSeconds() != null) {
                outcome.maxRuntimeMs = Math.max(outcome.maxRuntimeMs == null ? 0 : outcome.maxRuntimeMs,
                        (int) Math.round(result.timeSeconds() * 1000));
            }
            if (result.memoryKb() != null) {
                outcome.maxMemoryKb = Math.max(outcome.maxMemoryKb == null ? 0 : outcome.maxMemoryKb,
                        result.memoryKb());
            }

            if (result.accepted()) {
                outcome.passed++;
                continue;
            }

            outcome.verdict = result.verdict();
            outcome.failureMessage = truncate(result.failureMessage());
            if (stopOnFirstFailure) {
                return;
            }
        }
    }

    private Long save(SubmissionRequest request, Problem problem, Verdict verdict,
                      Outcome outcome, long elapsed) {
        return db.sql("""
                        INSERT INTO submissions (problem_id, player, language, source_code, verdict,
                                                 tests_passed, tests_total, max_runtime_ms,
                                                 max_memory_kb, failure_message, judged_in_ms)
                        VALUES (:problemId, :player, :language, :source, :verdict, :passed, :total,
                                :runtime, :memory, :failure, :judgedIn)
                        RETURNING id
                        """)
                .param("problemId", problem.id())
                .param("player", request.player())
                .param("language", request.language().name())
                .param("source", request.sourceCode())
                .param("verdict", verdict.name())
                .param("passed", outcome.passed)
                .param("total", outcome.total)
                .param("runtime", outcome.maxRuntimeMs)
                .param("memory", outcome.maxMemoryKb)
                .param("failure", outcome.failureMessage)
                .param("judgedIn", (int) elapsed)
                .query(Long.class)
                .single();
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        String trimmed = message.strip();
        return trimmed.length() <= MAX_FAILURE_MESSAGE
                ? trimmed
                : trimmed.substring(0, MAX_FAILURE_MESSAGE) + "\n... (truncated)";
    }

    /** Mutable tally carried across the two waves. */
    private static final class Outcome {
        private final int total;
        private int passed;
        private Verdict verdict;
        private String failureMessage;
        private Integer maxRuntimeMs;
        private Integer maxMemoryKb;

        private Outcome(int total) {
            this.total = total;
        }
    }

    public static class ProblemNotFoundException extends RuntimeException {
        public ProblemNotFoundException(String slug) {
            super("No problem with slug '" + slug + "'");
        }
    }
}
