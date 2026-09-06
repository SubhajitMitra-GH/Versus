package com.versus.duel;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * The facts every instance has to agree on, kept in Redis.
 *
 * <p>These used to be three fields in {@link DuelService}: a queue, a map of live duels
 * and a map of who is in which duel. In one process that is correct and fast. With two,
 * each process gets its own private copy, so two players could sit in separate queues
 * waiting for each other forever. Redis is the shared copy.
 *
 * <p>What is <em>not</em> here is the duel itself. A duel is owned by the instance that
 * created it and lives in that instance's memory; Redis only records which instance that
 * is, so the others know where to forward things. See {@link com.versus.duel.net.InstanceBus}.
 *
 * <p>Every key carries a TTL. If an instance dies mid-duel its keys would otherwise sit
 * there forever, and a player whose "in a duel" marker never expires can never queue again.
 */
@Component
public class DuelState {

    /** Longer than the longest possible duel, short enough that a crash self-heals. */
    private static final Duration TTL = Duration.ofHours(6);

    private static final String QUEUE  = "versus:duel:queue";   // list of player names, FIFO
    private static final String ACTIVE = "versus:duel:active";  // set of running duel ids
    private static final String CONN   = "versus:duel:conn:";   // per-player, expiring
    private static final String ALIVE  = "versus:duel:alive:";  // per-instance heartbeat

    /**
     * How long an instance stays "alive" after its last heartbeat. Long enough to absorb a
     * slow GC pause, short enough that a killed instance stops being matchable quickly.
     */
    private static final Duration HEARTBEAT_TTL = Duration.ofSeconds(30);

    private static String conn(String player)  { return CONN + player; }
    private static String inKey(String player) { return "versus:duel:in:" + player; }
    private static String ownerKey(long duel)  { return "versus:duel:owner:" + duel; }

    /**
     * Match or queue, in one indivisible step.
     *
     * <p>Redis runs a script to completion before it will look at anything else, which is
     * what makes this safe. Done as three separate commands from Java, two players
     * arriving at the same instant could both find the queue empty and both sit down to
     * wait — each one the other's match.
     *
     * <p>The loop discards two kinds of dead entry. A player who closed their tab, whose
     * connection key is gone. And every player belonging to an instance that has stopped
     * heartbeating — because a killed instance cannot clean up after itself, and matching
     * against its players would start a duel with someone nobody can reach, trapping the
     * live player until the duel timer expires an hour later.
     *
     * <p>Returns the opponent's name, or "" meaning "nobody was waiting, so you are now".
     */
    private static final String MATCH_OR_QUEUE = """
            redis.call('LREM', KEYS[1], 0, ARGV[1])
            while true do
              local waiting = redis.call('LPOP', KEYS[1])
              if not waiting then
                redis.call('RPUSH', KEYS[1], ARGV[1])
                return ''
              end
              if waiting ~= ARGV[1] then
                local instance = redis.call('HGET', ARGV[2] .. waiting, 'instance')
                if instance and redis.call('EXISTS', ARGV[3] .. instance) == 1 then
                  return waiting
                end
              end
            end
            """;

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<String> matchOrQueue;

    public DuelState(StringRedisTemplate redis) {
        this.redis = redis;
        this.matchOrQueue = new DefaultRedisScript<>(MATCH_OR_QUEUE, String.class);
    }

    // ---- who is connected, and to which instance -------------------------------------

    public void connected(String player, String instanceId, boolean authenticated) {
        redis.opsForHash().putAll(conn(player), Map.of(
                "instance", instanceId,
                "auth", Boolean.toString(authenticated)));
        redis.expire(conn(player), TTL);
    }

    public void disconnected(String player) {
        redis.delete(conn(player));
        redis.opsForList().remove(QUEUE, 0, player);
    }

    /** Which instance holds this player's socket, or null if they are not connected. */
    public String instanceOf(String player) {
        Object instance = redis.opsForHash().get(conn(player), "instance");
        return instance == null ? null : instance.toString();
    }

    /** Guests duel but are never rated, so this has to survive the trip between instances. */
    public boolean isAuthenticated(String player) {
        Object auth = redis.opsForHash().get(conn(player), "auth");
        return auth != null && Boolean.parseBoolean(auth.toString());
    }

    /**
     * "I am still running." Refreshed on a timer; if it stops, this instance's players
     * stop being matchable within {@link #HEARTBEAT_TTL}.
     */
    public void heartbeat(String instanceId) {
        redis.opsForValue().set(ALIVE + instanceId, "1", HEARTBEAT_TTL);
    }

    // ---- matchmaking -----------------------------------------------------------------

    /** @return the opponent to duel, or null if this player is now waiting. */
    public String matchOrQueue(String player) {
        String opponent = redis.execute(matchOrQueue, List.of(QUEUE), player, CONN, ALIVE);
        return opponent == null || opponent.isEmpty() ? null : opponent;
    }

    public void leaveQueue(String player) {
        redis.opsForList().remove(QUEUE, 0, player);
    }

    // ---- which duel a player is in, and who owns it -----------------------------------

    public void duelStarted(long duelId, String a, String b, String ownerInstance) {
        redis.opsForValue().set(inKey(a), Long.toString(duelId), TTL);
        redis.opsForValue().set(inKey(b), Long.toString(duelId), TTL);
        redis.opsForValue().set(ownerKey(duelId), ownerInstance, TTL);
        redis.opsForSet().add(ACTIVE, Long.toString(duelId));
    }

    public void duelEnded(long duelId, String a, String b) {
        redis.delete(List.of(inKey(a), inKey(b), ownerKey(duelId)));
        redis.opsForSet().remove(ACTIVE, Long.toString(duelId));
    }

    public Long duelOf(String player) {
        String id = redis.opsForValue().get(inKey(player));
        return id == null ? null : Long.valueOf(id);
    }

    /** Which instance is running this duel — the only one that may act on it. */
    public String ownerOf(long duelId) {
        return redis.opsForValue().get(ownerKey(duelId));
    }

    // ---- for /health -----------------------------------------------------------------

    public long waiting() {
        Long size = redis.opsForList().size(QUEUE);
        return size == null ? 0 : size;
    }

    public long activeDuels() {
        Long size = redis.opsForSet().size(ACTIVE);
        return size == null ? 0 : size;
    }
}
