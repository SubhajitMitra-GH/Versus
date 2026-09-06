package com.versus.duel.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.versus.duel.DuelState;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Delivers a message to a player, wherever their socket happens to be.
 *
 * <h2>The problem this solves</h2>
 * A WebSocket is a live wire between a browser and one specific Java process. It cannot be
 * moved, shared or stored — so with two instances running, instance 1 can match Alice
 * (whose socket it holds) against Bob (whose socket instance 2 holds), and then have no
 * way to tell Bob the duel started.
 *
 * <p>The fix is not to move the socket but to move the message. Every instance listens on
 * a Redis channel named after itself. To reach Bob, instance 1 looks up which instance
 * owns him and publishes there; instance 2 receives it and writes to the socket it
 * already has. Redis pub/sub does the carrying, so nothing new had to be built.
 *
 * <h2>Two kinds of traffic</h2>
 * <ul>
 *   <li>{@code PLAYER} — a message bound for a player's screen.</li>
 *   <li>{@code SUBMIT} / {@code LEAVE} — something that happened to a player here, but
 *       which only the instance <em>owning</em> their duel can act on, because that is
 *       where the duel object lives.</li>
 * </ul>
 */
@Component
public class InstanceBus implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(InstanceBus.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** What another instance can ask this one to do to a duel it owns. */
    public interface RemoteCommands {
        void submit(String player, String language, String sourceCode);
        void leave(String player);
    }

    /**
     * Identifies this process. Random per start, so two instances never collide and a
     * restarted instance is never mistaken for its former self.
     */
    private final String instanceId = UUID.randomUUID().toString().substring(0, 8);

    private final StringRedisTemplate redis;
    private final RedisConnectionFactory connections;
    private final DuelState state;

    /** Sockets held by THIS process, by player name. The one thing Redis cannot hold. */
    private final Map<String, PlayerConnection> local = new ConcurrentHashMap<>();

    private RedisMessageListenerContainer container;
    private volatile RemoteCommands commands;

    public InstanceBus(StringRedisTemplate redis, RedisConnectionFactory connections, DuelState state) {
        this.redis = redis;
        this.connections = connections;
        this.state = state;
    }

    /**
     * Set by DuelService after construction rather than injected, because the dependency
     * runs both ways: the service sends through the bus, and the bus hands the service
     * work that arrived from another instance.
     */
    public void bind(RemoteCommands commands) {
        this.commands = commands;
    }

    public String instanceId() {
        return instanceId;
    }

    /**
     * Tells the others this instance is still here. Its absence is what stops a killed
     * instance's queued players from being matched against — see DuelState's match script.
     * Runs immediately at startup too, so this instance is matchable from its first second.
     */
    @Scheduled(initialDelay = 0, fixedDelay = 10_000)
    void heartbeat() {
        state.heartbeat(instanceId);
    }

    @PostConstruct
    void subscribe() {
        state.heartbeat(instanceId);
        container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connections);
        container.afterPropertiesSet();
        container.addMessageListener(this, new ChannelTopic(channel(instanceId)));
        container.start();
        log.info("Instance {} listening on {}", instanceId, channel(instanceId));
    }

    @PreDestroy
    void unsubscribe() {
        if (container != null) {
            container.stop();
        }
    }

    private static String channel(String instance) {
        return "versus:duel:inst:" + instance;
    }

    // ---- sending ---------------------------------------------------------------------

    public void register(PlayerConnection connection) {
        local.put(connection.player(), connection);
        state.connected(connection.player(), instanceId, connection.isAuthenticated());
    }

    public void unregister(PlayerConnection connection) {
        // Only if this connection is still the current one. A player who reconnects fast
        // enough would otherwise have their new socket removed by the old one's cleanup.
        local.remove(connection.player(), connection);
        state.disconnected(connection.player());
    }

    public PlayerConnection localConnection(String player) {
        return local.get(player);
    }

    /** Sends to a player whether their socket is here or on another instance. */
    public void send(String player, Map<String, ?> payload) {
        PlayerConnection here = local.get(player);
        if (here != null) {
            here.send(payload);
            return;
        }
        String instance = state.instanceOf(player);
        if (instance == null || instance.equals(instanceId)) {
            // Not here and Redis does not know them: they disconnected. Normal, not an error.
            log.debug("No socket anywhere for {}", player);
            return;
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("kind", "PLAYER");
        envelope.put("player", player);
        envelope.put("payload", payload);
        publish(instance, envelope);
    }

    /** Hands a submission to whichever instance is running that player's duel. */
    public void forwardSubmit(String ownerInstance, String player, String language, String sourceCode) {
        publish(ownerInstance, Map.of(
                "kind", "SUBMIT",
                "player", player,
                "language", language,
                "source", sourceCode));
    }

    /** Tells the duel's owner that this player just disappeared. */
    public void forwardLeave(String ownerInstance, String player) {
        publish(ownerInstance, Map.of("kind", "LEAVE", "player", player));
    }

    private void publish(String instance, Map<String, ?> envelope) {
        try {
            redis.convertAndSend(channel(instance), JSON.writeValueAsString(envelope));
        } catch (Exception e) {
            log.warn("Could not publish to instance {}: {}", instance, e.getMessage());
        }
    }

    // ---- receiving -------------------------------------------------------------------

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            JsonNode node = JSON.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
            String player = node.path("player").asText();
            switch (node.path("kind").asText()) {
                case "PLAYER" -> {
                    PlayerConnection here = local.get(player);
                    if (here != null) {
                        here.send(JSON.convertValue(node.path("payload"), Map.class));
                    }
                }
                case "SUBMIT" -> {
                    if (commands != null) {
                        commands.submit(player, node.path("language").asText(), node.path("source").asText());
                    }
                }
                case "LEAVE" -> {
                    if (commands != null) {
                        commands.leave(player);
                    }
                }
                default -> log.warn("Unknown bus message: {}", node.path("kind").asText());
            }
        } catch (Exception e) {
            log.warn("Bad bus message: {}", e.getMessage());
        }
    }
}
