package com.versus.judge0;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Talks to a Judge0 server: send source code and an input, get back a verdict.
 *
 * <p>This is the whole of our code-execution layer. The sandboxing — Linux namespaces
 * and cgroups, the memory ceiling, the network being cut off — all happens on the
 * server. We are a HTTP client and nothing more, which is exactly the point: an
 * off-the-shelf judge means we do not maintain isolation code.
 *
 * <p>Thread-safe and cheap to share; create one and reuse it.
 */
public class Judge0Client {

    /** Where to find the server. Override with the JUDGE0_URL environment variable. */
    private static final String DEFAULT_BASE_URL = "http://16.171.175.7:2358";

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Judge0 rejects batches bigger than MAX_SUBMISSION_BATCH_SIZE, which defaults to 20.
     * We chunk to that rather than raising the server limit, so this client works against
     * any Judge0 — including a hosted one whose config we do not control.
     */
    private static final int MAX_BATCH = 20;

    /** How often to ask whether a batch has finished. */
    private static final Duration POLL_INTERVAL = Duration.ofMillis(120);

    private final String baseUrl;
    private final HttpClient http;
    private final Duration requestTimeout;

    public Judge0Client(String baseUrl) {
        this(baseUrl, Duration.ofSeconds(60));
    }

    public Judge0Client(String baseUrl, Duration requestTimeout) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.requestTimeout = requestTimeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** Reads JUDGE0_URL from the environment, falling back to the known server. */
    public static Judge0Client fromEnvironment() {
        String url = System.getenv("JUDGE0_URL");
        return new Judge0Client(url == null || url.isBlank() ? DEFAULT_BASE_URL : url);
    }

    /** True if the server is reachable and answering. */
    public boolean isHealthy() {
        try {
            HttpResponse<String> response = send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/about")).GET());
            return response.statusCode() == 200;
        } catch (Judge0Exception e) {
            return false;
        }
    }

    /**
     * Runs one program against one input and judges the output.
     *
     * @param expectedOutput the correct answer, or null to just run it and capture output
     *                       (used for the "run" button, where there is nothing to compare to)
     */
    public ExecutionResult run(Language language,
                               String sourceCode,
                               String stdin,
                               String expectedOutput,
                               ExecutionLimits limits) {

        ObjectNode body = JSON.createObjectNode();
        body.put("language_id", language.judge0Id());

        // Everything the player controls is sent base64-encoded. Source code is arbitrary
        // text — quotes, backslashes, null bytes, emoji — and base64 makes it impossible
        // for any of it to break out of the JSON or confuse the server's parser.
        body.put("source_code", encode(sourceCode));
        body.put("stdin", encode(stdin));
        if (expectedOutput != null) {
            body.put("expected_output", encode(expectedOutput));
        }

        body.put("cpu_time_limit", limits.cpuSeconds());
        body.put("wall_time_limit", limits.wallSeconds());
        body.put("memory_limit", limits.memoryKb());

        // wait=true holds the HTTP connection open until the program has finished, so we
        // get the verdict in one call instead of polling. Simple, and fine at our scale.
        // Judge0 advises against it under heavy load — that is a step 7 problem.
        String url = baseUrl + "/submissions?base64_encoded=true&wait=true";

        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(writeJson(body), StandardCharsets.UTF_8)));

        if (response.statusCode() != 201 && response.statusCode() != 200) {
            throw new Judge0Exception(
                    "Judge0 returned HTTP " + response.statusCode() + ": " + response.body());
        }
        return parse(readJson(response.body()));
    }

    /** Convenience: default limits. */
    public ExecutionResult run(Language language, String sourceCode, String stdin, String expectedOutput) {
        return run(language, sourceCode, stdin, expectedOutput, ExecutionLimits.defaults());
    }

    /**
     * Runs the same program against many inputs in one go.
     *
     * <p>Far faster than calling {@link #run} in a loop: a round trip to the server is
     * ~200ms, so 20 sequential tests spend 4 seconds purely waiting on the network. As a
     * batch that is two requests plus polling.
     *
     * <p>Results come back in the same order as the test cases.
     */
    public List<ExecutionResult> runBatch(Language language,
                                          String sourceCode,
                                          List<TestCase> tests,
                                          ExecutionLimits limits) {
        if (tests.isEmpty()) {
            return List.of();
        }

        List<String> tokens = new ArrayList<>(tests.size());
        for (int start = 0; start < tests.size(); start += MAX_BATCH) {
            List<TestCase> chunk = tests.subList(start, Math.min(start + MAX_BATCH, tests.size()));
            tokens.addAll(submitChunk(language, sourceCode, chunk, limits));
        }
        return awaitResults(tokens);
    }

    private List<String> submitChunk(Language language, String sourceCode,
                                     List<TestCase> chunk, ExecutionLimits limits) {
        ObjectNode payload = JSON.createObjectNode();
        var array = payload.putArray("submissions");
        for (TestCase test : chunk) {
            ObjectNode one = array.addObject();
            one.put("language_id", language.judge0Id());
            one.put("source_code", encode(sourceCode));
            one.put("stdin", encode(test.stdin()));
            one.put("expected_output", encode(test.expectedOutput()));
            one.put("cpu_time_limit", limits.cpuSeconds());
            one.put("wall_time_limit", limits.wallSeconds());
            one.put("memory_limit", limits.memoryKb());
        }

        HttpResponse<String> response = send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/submissions/batch?base64_encoded=true"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                writeJson(payload), StandardCharsets.UTF_8)));

        if (response.statusCode() != 201 && response.statusCode() != 200) {
            throw new Judge0Exception(
                    "Judge0 rejected the batch (HTTP " + response.statusCode() + "): " + response.body());
        }

        List<String> tokens = new ArrayList<>(chunk.size());
        for (JsonNode node : readJson(response.body())) {
            tokens.add(node.path("token").asText());
        }
        return tokens;
    }

    /**
     * Polls until every submission has left the queue.
     *
     * <p>The batch endpoint has no wait=true, so polling is the only option. Status ids
     * 1 and 2 mean queued and running; anything higher is a finished verdict.
     */
    private List<ExecutionResult> awaitResults(List<String> tokens) {
        long deadline = System.nanoTime() + requestTimeout.toNanos();

        while (true) {
            List<JsonNode> nodes = new ArrayList<>(tokens.size());
            for (int start = 0; start < tokens.size(); start += MAX_BATCH) {
                String joined = String.join(",", tokens.subList(start,
                        Math.min(start + MAX_BATCH, tokens.size())));
                HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(
                        baseUrl + "/submissions/batch?tokens=" + joined + "&base64_encoded=true")).GET());
                readJson(response.body()).path("submissions").forEach(nodes::add);
            }

            boolean finished = nodes.stream().allMatch(n -> n.path("status").path("id").asInt(0) > 2);
            if (finished) {
                return nodes.stream().map(this::parse).collect(Collectors.toList());
            }
            if (System.nanoTime() > deadline) {
                throw new Judge0Exception("Judge0 did not finish " + tokens.size()
                        + " submissions within " + requestTimeout);
            }
            try {
                Thread.sleep(POLL_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Judge0Exception("Interrupted while waiting for Judge0", e);
            }
        }
    }

    private ExecutionResult parse(JsonNode node) {
        JsonNode status = node.path("status");
        int statusId = status.path("id").asInt(13);

        return new ExecutionResult(
                Verdict.fromJudge0StatusId(statusId),
                decode(node.path("stdout")),
                // Judge0 splits crash detail across stderr and a free-text "message" field;
                // whichever is populated is the one worth showing.
                firstNonBlank(decode(node.path("stderr")), decode(node.path("message"))),
                decode(node.path("compile_output")),
                node.path("time").isNull() ? null : node.path("time").asDouble(),
                node.path("memory").isNull() ? null : node.path("memory").asInt(),
                status.path("description").asText("Unknown"));
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) {
        try {
            return http.send(builder.timeout(requestTimeout).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new Judge0Exception("Could not reach Judge0 at " + baseUrl, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Judge0Exception("Interrupted while waiting for Judge0", e);
        }
    }

    private static String encode(String value) {
        return Base64.getEncoder()
                .encodeToString((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Judge0 returns these fields base64-encoded, or JSON null when there is nothing.
     *
     * <p>Uses the MIME decoder, not the plain one: Judge0 appends a newline to its base64
     * ("Nwo=\n"), and the strict decoder throws on any character outside the alphabet.
     */
    private static String decode(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        return new String(Base64.getMimeDecoder().decode(node.asText()), StandardCharsets.UTF_8);
    }

    private static String firstNonBlank(String a, String b) {
        return (a != null && !a.isBlank()) ? a : b;
    }

    private static String writeJson(ObjectNode node) {
        try {
            return JSON.writeValueAsString(node);
        } catch (IOException e) {
            throw new Judge0Exception("Could not build request JSON", e);
        }
    }

    private static JsonNode readJson(String body) {
        try {
            return JSON.readTree(body);
        } catch (IOException e) {
            throw new Judge0Exception("Judge0 sent a response we could not parse: " + body, e);
        }
    }

    /** Something went wrong talking to Judge0 — never the player's fault. */
    public static class Judge0Exception extends RuntimeException {
        public Judge0Exception(String message) {
            super(message);
        }

        public Judge0Exception(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
