package com.versus.duel.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.versus.auth.TokenService;
import com.versus.duel.DuelService;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The live connection between a player's browser and the duel.
 *
 * <p>A duel needs the server to push — "your opponent just passed 12 of 21 tests" arrives
 * with no request behind it. That is what a WebSocket is for, and it is the difference
 * between this feeling like a game and feeling like a form.
 *
 * <h2>Protocol</h2>
 * Client sends: {@code {"type":"JOIN"}} and
 * {@code {"type":"SUBMIT","language":"PYTHON","sourceCode":"..."}}.
 * Server sends: QUEUED, MATCH_FOUND, JUDGING, RESULT, OPPONENT_PROGRESS, MATCH_OVER, ERROR.
 */
@Component
public class DuelWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(DuelWebSocketHandler.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_SOURCE_CHARS = 64_000;

    private final DuelService duels;
    private final TokenService tokens;
    private final InstanceBus bus;
    private final boolean allowGuests;
    private final Map<String, PlayerConnection> connections = new ConcurrentHashMap<>();

    public DuelWebSocketHandler(DuelService duels,
                                TokenService tokens,
                                InstanceBus bus,
                                @Value("${versus.auth.allow-guests}") boolean allowGuests) {
        this.duels = duels;
        this.tokens = tokens;
        this.bus = bus;
        this.allowGuests = allowGuests;
    }

    /**
     * Establishes who is on the other end of this socket.
     *
     * <p>A signed token is the identity. Verifying it needs no call to user-service —
     * the signature alone proves the token was issued by something holding the shared
     * secret, and a player editing the username inside it invalidates that signature.
     *
     * <p>A player with no token connects as a guest when guests are allowed. Guests can
     * duel but are not rated, because there is no account for a rating to belong to.
     * Their name is prefixed so it can never collide with a registered username.
     */
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String token = queryParam(session, "token");
        String player = tokens.verify(token)
                .map(TokenService.AuthenticatedUser::username)
                .orElse(null);
        boolean authenticated = player != null;

        if (!authenticated) {
            if (!allowGuests) {
                close(session, "Sign in to duel");
                return;
            }
            String requested = queryParam(session, "player");
            if (requested == null || requested.isBlank()) {
                close(session, "Provide ?token= or ?player= to connect");
                return;
            }
            // "guest-" makes it impossible to impersonate a registered player, and makes
            // it obvious in logs and history which duels were unrated.
            player = "guest-" + requested.replaceAll("[^A-Za-z0-9_-]", "").trim();
            if (player.equals("guest-")) {
                close(session, "That name cannot be used");
                return;
            }
        }

        PlayerConnection connection = new PlayerConnection(player, session, authenticated);
        connections.put(session.getId(), connection);
        // Records in Redis that this player's socket lives on this instance, so another
        // instance knows where to forward messages meant for them.
        bus.register(connection);
        connection.send(Map.of("type", "CONNECTED", "player", player, "rated", authenticated));
        log.info("{} connected ({})", player, authenticated ? "signed in" : "guest");
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        PlayerConnection connection = connections.get(session.getId());
        if (connection == null) {
            return;
        }
        try {
            JsonNode node = JSON.readTree(message.getPayload());
            switch (node.path("type").asText()) {
                case "JOIN" -> duels.join(connection);
                case "SUBMIT" -> handleSubmit(connection, node);
                case "PING" -> connection.send(Map.of("type", "PONG"));
                default -> connection.send(Map.of(
                        "type", "ERROR", "message", "Unknown message type"));
            }
        } catch (Exception e) {
            log.warn("Bad message from {}: {}", connection.player(), e.getMessage());
            connection.send(Map.of("type", "ERROR", "message", "Could not read that message"));
        }
    }

    private void handleSubmit(PlayerConnection connection, JsonNode node) {
        String source = node.path("sourceCode").asText("");
        String language = node.path("language").asText("PYTHON");

        if (source.isBlank()) {
            connection.send(Map.of("type", "ERROR", "message", "No code submitted"));
            return;
        }
        if (source.length() > MAX_SOURCE_CHARS) {
            connection.send(Map.of("type", "ERROR", "message", "That submission is too large"));
            return;
        }
        duels.submit(connection, language, source);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        PlayerConnection connection = connections.remove(session.getId());
        if (connection != null) {
            // Leaving mid-duel hands the win to the opponent, which is the only fair
            // reading of closing the tab while someone is racing you. Done before
            // unregistering, so the duel's owner can still be looked up.
            duels.leave(connection);
            bus.unregister(connection);
            log.info("{} disconnected ({})", connection.player(), status.getCode());
        }
    }

    private String queryParam(WebSocketSession session, String name) {
        URI uri = session.getUri();
        if (uri == null || uri.getQuery() == null) {
            return null;
        }
        for (String pair : uri.getQuery().split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2 && parts[0].equals(name)) {
                return java.net.URLDecoder.decode(parts[1], java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private void close(WebSocketSession session, String reason) {
        try {
            session.close(CloseStatus.POLICY_VIOLATION.withReason(reason));
        } catch (Exception ignored) {
            // Already gone.
        }
    }
}
