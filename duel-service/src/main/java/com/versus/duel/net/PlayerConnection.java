package com.versus.duel.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Map;

/**
 * One player's live socket.
 *
 * <p>Wraps the raw session so the rest of the code can just call {@code send(map)} and
 * never think about JSON, IO errors or thread safety.
 */
public class PlayerConnection {

    private static final Logger log = LoggerFactory.getLogger(PlayerConnection.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String player;
    private final WebSocketSession session;
    private final boolean authenticated;

    public PlayerConnection(String player, WebSocketSession session, boolean authenticated) {
        this.player = player;
        this.session = session;
        this.authenticated = authenticated;
    }

    public String player() {
        return player;
    }

    /** Guests can duel, but their results move nobody's rating. */
    public boolean isAuthenticated() {
        return authenticated;
    }

    public boolean isOpen() {
        return session.isOpen();
    }

    /**
     * Sends one message.
     *
     * <p>Synchronized because a WebSocketSession does not tolerate concurrent writes, and
     * messages genuinely do arrive from different threads — the judging pool, the
     * opponent's socket thread, and the duel's own timers.
     *
     * <p>A failed send is logged and swallowed. A dropped connection is normal (closed
     * tab, lost wifi) and is handled by the disconnect path, not by throwing here.
     */
    public void send(Map<String, ?> message) {
        if (!session.isOpen()) {
            return;
        }
        try {
            String json = JSON.writeValueAsString(message);
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException | IllegalStateException e) {
            log.debug("Could not send to {}: {}", player, e.getMessage());
        }
    }
}
