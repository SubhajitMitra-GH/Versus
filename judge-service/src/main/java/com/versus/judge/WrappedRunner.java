package com.versus.judge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.versus.judge.domain.TestCase;
import com.versus.judge0.ExecutionLimits;
import com.versus.judge0.ExecutionResult;
import com.versus.judge0.Judge0Client;
import com.versus.judge0.Language;
import com.versus.judge0.Verdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Runs every test of a submission inside a <em>single</em> Judge0 sandbox.
 *
 * <p>Judge0 charges a full sandbox build per submission, plus a full compile for
 * compiled languages. Measured on our t3.small that is ~370ms per test for Python and
 * ~1400ms for Java — against ~25ms of actual program execution. Sending one submission
 * per test pays that toll N times to run the identical program.
 *
 * <p>So instead we send one submission: a wrapper program of our own that carries the
 * player's source and every input, and runs the player's program once per input as a
 * subprocess. One sandbox, one compile, N cheap process spawns.
 *
 * <h2>What this trades away</h2>
 * Per-test isolation. All tests share one sandbox, so a submission that exhausts the
 * box's memory takes the whole run down rather than failing one test. Judge0's outer
 * protections — no network, memory ceiling, process ceiling, read-only filesystem —
 * still apply to the box and therefore to every test inside it.
 *
 * <h2>Why nothing about the answers goes in the wrapper</h2>
 * The player's code executes in the same sandbox and can read any file we put there, so
 * the wrapper carries the inputs and nothing else. It reports what each run printed; the
 * comparison that decides the verdict happens here, on the server.
 *
 * <p>An earlier version sent a SHA-256 of each expected output so the wrapper could stop
 * early on a mismatch. That was unsound: for a problem answered "YES"/"NO" or with a
 * small integer, a submission could read those hashes and brute-force them instantly.
 * Hashing hides nothing when the input space is tiny. Removing it costs almost nothing —
 * early exit mattered when a test was a 370ms sandbox, and inside the wrapper it is a
 * ~20ms subprocess. Crashes and timeouts still stop the run early; neither requires
 * knowing the right answer.
 */
@Component
public class WrappedRunner {

    private static final Logger log = LoggerFactory.getLogger(WrappedRunner.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String RESULT_MARKER = "__VERSUS_RESULT__";

    /**
     * Judge0 refuses limits above its own configured maxima (MAX_CPU_TIME_LIMIT /
     * MAX_WALL_TIME_LIMIT) with a 422. We clamp rather than let a many-test submission
     * be rejected outright — running with a slightly tight ceiling beats not running.
     */
    private static final double MAX_CPU_SECONDS = 60;
    private static final double MAX_WALL_SECONDS = 90;

    /** Wrapper templates, by language. Languages absent here fall back to per-test runs. */
    private static final Map<Language, String> TEMPLATES = Map.of(
            Language.PYTHON, "wrappers/python.py",
            Language.JAVA, "wrappers/java.txt",
            Language.CPP, "wrappers/cpp.txt");

    private final Judge0Client judge0;

    public WrappedRunner(Judge0Client judge0) {
        this.judge0 = judge0;
    }

    public boolean supports(Language language) {
        return TEMPLATES.containsKey(language);
    }

    /**
     * @return one result per test, in order. May be SHORTER than {@code tests} — the
     *         wrapper stops at the first failure, and the missing entries simply never ran.
     */
    public List<TestOutcome> run(Language language,
                                 String playerSource,
                                 List<TestCase> tests,
                                 ExecutionLimits limits) {

        String wrapper = buildWrapper(language, playerSource, tests, limits);

        // The wrapper needs room for every test plus its own overhead, so the outer
        // limits are deliberately looser than any single test's. The per-test timeout is
        // enforced inside the wrapper, where it belongs.
        ExecutionLimits outer = new ExecutionLimits(
                Math.min(limits.cpuSeconds() * tests.size() + 5, MAX_CPU_SECONDS),
                Math.min(limits.wallSeconds() * tests.size() + 10, MAX_WALL_SECONDS),
                limits.memoryKb());

        ExecutionResult result = judge0.run(language, wrapper, "", null, outer);

        if (result.verdict() == Verdict.COMPILATION_ERROR) {
            return List.of(TestOutcome.compileError(result.failureMessage()));
        }
        return parseReport(result, tests.size());
    }

    private String buildWrapper(Language language, String playerSource,
                                List<TestCase> tests, ExecutionLimits limits) {
        String template = readTemplate(TEMPLATES.get(language));

        List<String> inputs = new ArrayList<>(tests.size());
        for (TestCase test : tests) {
            inputs.add(quote(encode(test.input())));
        }
        // Java and C++ want an array initialiser; Python wants a list literal.
        boolean braces = language == Language.JAVA || language == Language.CPP;
        String inputsLiteral = braces
                ? "{" + String.join(", ", inputs) + "}"
                : "[" + String.join(", ", inputs) + "]";

        return template
                .replace("__PLAYER_SOURCE__", encode(playerSource))
                .replace("__INPUTS__", inputsLiteral)
                .replace("__TIME_LIMIT__", String.valueOf(limits.cpuSeconds()));
    }

    /**
     * Pulls our JSON report out of the sandbox's stdout.
     *
     * <p>Split on the last marker, not the first: nothing should print the marker before
     * us, but a player's program echoing its own input could, and the report we wrote is
     * always the final one.
     */
    private List<TestOutcome> parseReport(ExecutionResult result, int expectedCount) {
        String stdout = result.stdout() == null ? "" : result.stdout();
        int marker = stdout.lastIndexOf(RESULT_MARKER);

        if (marker < 0) {
            // The wrapper never got to print. The sandbox itself was killed — the whole
            // run exceeded the outer time or memory ceiling.
            log.warn("Wrapper produced no report (verdict {}), treating as run failure",
                    result.verdict());
            return List.of(TestOutcome.harnessFailure(
                    result.verdict() == Verdict.ACCEPTED ? Verdict.INTERNAL_ERROR : result.verdict(),
                    result.failureMessage()));
        }

        String json = stdout.substring(marker + RESULT_MARKER.length()).trim();
        try {
            List<TestOutcome> outcomes = new ArrayList<>(expectedCount);
            for (JsonNode node : JSON.readTree(json)) {
                outcomes.add(TestOutcome.from(node));
            }
            return outcomes;
        } catch (IOException e) {
            log.error("Could not parse wrapper report: {}", json.substring(0, Math.min(200, json.length())));
            return List.of(TestOutcome.harnessFailure(Verdict.INTERNAL_ERROR,
                    "Judge harness produced unreadable output"));
        }
    }

    /**
     * Trailing spaces on a line and trailing blank lines never make an answer wrong.
     * Must match the wrapper's own normaliser exactly.
     */
    public static String normalise(String text) {
        if (text == null) {
            return "";
        }
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            out.append(line.stripTrailing()).append('\n');
        }
        while (!out.isEmpty() && out.charAt(out.length() - 1) == '\n') {
            out.setLength(out.length() - 1);
        }
        return out.toString();
    }

    private static String readTemplate(String path) {
        try (var stream = new ClassPathResource(path).getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing wrapper template " + path, e);
        }
    }

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(
                (value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
    }

    private static String quote(String value) {
        return "\"" + value + "\"";
    }

    /** What happened to one test inside the wrapper. */
    public record TestOutcome(Verdict verdict, String stdout, String stderr, Integer ms) {

        static TestOutcome from(JsonNode node) {
            String status = node.path("status").asText();
            Integer ms = node.path("ms").isMissingNode() ? null : node.path("ms").asInt();
            return switch (status) {
                case "OK" -> new TestOutcome(null, decode(node.path("stdout")), null, ms);
                case "TIMEOUT" -> new TestOutcome(Verdict.TIME_LIMIT_EXCEEDED, null, null, ms);
                case "ERROR" -> new TestOutcome(Verdict.RUNTIME_ERROR, null,
                        decode(node.path("stderr")), ms);
                case "COMPILE_ERROR" -> new TestOutcome(Verdict.COMPILATION_ERROR, null,
                        decode(node.path("stderr")), ms);
                default -> new TestOutcome(Verdict.INTERNAL_ERROR, null,
                        decode(node.path("stderr")), ms);
            };
        }

        static TestOutcome compileError(String message) {
            return new TestOutcome(Verdict.COMPILATION_ERROR, null, message, null);
        }

        static TestOutcome harnessFailure(Verdict verdict, String message) {
            return new TestOutcome(verdict, null, message, null);
        }

        /** Null verdict means the program ran cleanly; correctness is decided by the caller. */
        public boolean ran() {
            return verdict == null;
        }

        private static String decode(JsonNode node) {
            return node.isMissingNode() || node.isNull()
                    ? null
                    : new String(Base64.getMimeDecoder().decode(node.asText()), StandardCharsets.UTF_8);
        }
    }
}
