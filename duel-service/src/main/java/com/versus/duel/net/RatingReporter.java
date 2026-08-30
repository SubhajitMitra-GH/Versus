package com.versus.duel.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tells user-service that a duel finished, so ratings can move.
 *
 * <p>Fire-and-forget on a background thread, on purpose. The players have already been
 * told who won; making them wait on a rating update — or worse, showing them an error
 * because user-service is slow — would be the tail wagging the dog. If this call fails,
 * duel-service has still recorded the duel, and the rating can be replayed from that.
 */
@Component
public class RatingReporter {

    private static final Logger log = LoggerFactory.getLogger(RatingReporter.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String baseUrl;
    private final String apiKey;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final ExecutorService reporting = Executors.newFixedThreadPool(2);

    public RatingReporter(@Value("${versus.user.url}") String baseUrl,
                          @Value("${versus.user.internal-api-key}") String apiKey) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.apiKey = apiKey;
    }

    public void report(long duelId, String winner, String loser) {
        if (winner == null || loser == null) {
            return;     // abandoned duel: nothing to rate
        }
        reporting.submit(() -> send(duelId, winner, loser));
    }

    private void send(long duelId, String winner, String loser) {
        ObjectNode body = JSON.createObjectNode();
        body.put("duelId", duelId);
        body.put("winner", winner);
        body.put("loser", loser);
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/internal/ratings/duel"))
                            .header("Content-Type", "application/json")
                            .header("X-Internal-Key", apiKey)
                            .timeout(Duration.ofSeconds(10))
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    JSON.writeValueAsString(body), StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() == 200) {
                log.info("Rated duel {}: {}", duelId, response.body());
            } else {
                log.warn("Rating duel {} failed: HTTP {} {}", duelId,
                        response.statusCode(), response.body());
            }
        } catch (Exception e) {
            log.warn("Could not report duel {} for rating: {}", duelId, e.toString());
        }
    }
}
