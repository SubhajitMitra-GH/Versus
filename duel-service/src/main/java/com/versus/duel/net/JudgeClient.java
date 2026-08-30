package com.versus.duel.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Calls judge-service over HTTP.
 *
 * <p>This is the seam between the two services. duel-service knows nothing about Judge0,
 * sandboxes, or test cases — it asks for a problem and asks for a verdict. That is what
 * makes the split worth having: the whole judging stack can be rebuilt behind this
 * interface without the duel noticing.
 */
@Component
public class JudgeClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    public JudgeClient(@Value("${versus.judge.url}") String baseUrl) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    /** Picks the problem a duel will be fought over. */
    public JsonNode randomProblem(int minRating, int maxRating) {
        return get("/api/problems/random?minRating=" + minRating + "&maxRating=" + maxRating,
                Duration.ofSeconds(10));
    }

    /** Full statement plus worked examples, for showing to the players. */
    public JsonNode problem(String slug) {
        return get("/api/problems/" + URLEncoder.encode(slug, StandardCharsets.UTF_8),
                Duration.ofSeconds(10));
    }

    /**
     * Judges one attempt.
     *
     * <p>The timeout is generous because judging is genuinely slow — up to ~5s for Java
     * across 27 tests. Anything less would fail honest submissions.
     */
    public JsonNode judge(String problemSlug, String language, String sourceCode, String player) {
        ObjectNode body = JSON.createObjectNode();
        body.put("problemSlug", problemSlug);
        body.put("language", language);
        body.put("sourceCode", sourceCode);
        body.put("player", player);

        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/submissions"))
                            .header("Content-Type", "application/json")
                            .timeout(Duration.ofSeconds(60))
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    JSON.writeValueAsString(body), StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() != 200) {
                throw new JudgeUnavailableException(
                        "judge-service returned HTTP " + response.statusCode() + ": " + response.body());
            }
            return JSON.readTree(response.body());
        } catch (IOException e) {
            throw new JudgeUnavailableException("Could not reach judge-service at " + baseUrl, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new JudgeUnavailableException("Interrupted while judging", e);
        }
    }

    private JsonNode get(String path, Duration timeout) {
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(timeout).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new JudgeUnavailableException(
                        "judge-service returned HTTP " + response.statusCode() + " for " + path);
            }
            return JSON.readTree(response.body());
        } catch (IOException e) {
            throw new JudgeUnavailableException("Could not reach judge-service at " + baseUrl, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new JudgeUnavailableException("Interrupted calling judge-service", e);
        }
    }

    /** The judge is down. Never counted against a player. */
    public static class JudgeUnavailableException extends RuntimeException {
        public JudgeUnavailableException(String message) {
            super(message);
        }

        public JudgeUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
