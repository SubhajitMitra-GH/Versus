package com.versus.duel;

import com.fasterxml.jackson.databind.JsonNode;
import com.versus.duel.domain.Duel;
import com.versus.duel.domain.DuelRepository;
import com.versus.duel.net.InstanceBus;
import com.versus.duel.net.JudgeClient;
import com.versus.duel.net.PlayerConnection;
import com.versus.duel.net.RatingReporter;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Matchmaking and the life of a duel.
 *
 * <p>Two players wait, get paired on the same problem, and race. The first correct answer
 * wins. While they work, each sees the other's attempts land — not their code, only
 * whether it passed and how far it got.
 *
 * <h2>Where state lives</h2>
 * The queue, and the record of who is in which duel, are in Redis ({@link DuelState}) so
 * that every instance sees the same ones. The duel object itself stays in the memory of
 * the instance that created it, because a duel is a few minutes of fast back-and-forth and
 * a round trip to Redis on every transition would tax the one thing that must feel
 * immediate.
 *
 * <p>That instance is the duel's <em>owner</em>. Only it may judge an attempt or end the
 * duel. Anything that happens to a player on another instance — a submission, a
 * disconnect — is forwarded to the owner over {@link InstanceBus}, and its messages come
 * back the same way. This is what lets two instances run at once.
 *
 * <p>The remaining cost is that a duel does not survive its owner restarting. So do the
 * sockets, so today that changes nothing; it starts to matter only once players can
 * reconnect to a duel in progress.
 */
@Service
public class DuelService implements InstanceBus.RemoteCommands {

    private static final Logger log = LoggerFactory.getLogger(DuelService.class);

    private final JudgeClient judge;
    private final DuelRepository duels;
    private final RatingReporter ratings;
    private final DuelState state;
    private final InstanceBus bus;
    private final int minRating;
    private final int maxRating;
    private final long maxDurationMs;
    private final int maxDurationMinutes;

    /** Duels this instance owns. Not shared — that is the point of ownership. */
    private final Map<Long, LiveDuel> owned = new ConcurrentHashMap<>();

    /**
     * Judging takes 0.6-5s. Doing it on the WebSocket thread would freeze that player's
     * connection — including the messages telling them their opponent just won.
     */
    private final ExecutorService judging = Executors.newFixedThreadPool(8);

    public DuelService(JudgeClient judge,
                       DuelRepository duels,
                       RatingReporter ratings,
                       DuelState state,
                       InstanceBus bus,
                       @Value("${versus.duel.min-rating}") int minRating,
                       @Value("${versus.duel.max-rating}") int maxRating,
                       @Value("${versus.duel.max-duration-minutes}") int maxDurationMinutes) {
        this.judge = judge;
        this.duels = duels;
        this.ratings = ratings;
        this.state = state;
        this.bus = bus;
        this.minRating = minRating;
        this.maxRating = maxRating;
        this.maxDurationMinutes = maxDurationMinutes;
        this.maxDurationMs = maxDurationMinutes * 60_000L;
    }

    /** Registered after construction: the bus calls back into this service. */
    @PostConstruct
    void bindToBus() {
        bus.bind(this);
    }

    /**
     * A player, without their socket.
     *
     * <p>Only one instance holds a given player's connection, so a duel cannot hold two
     * {@code PlayerConnection}s any more. It holds names, and messages are addressed by
     * name. The rated flag travels with the name because the owning instance has to know
     * whether the result moves anyone's rating, and it may never have seen this player.
     */
    private record Player(String name, boolean rated) {}

    private record LiveDuel(Duel duel, Player a, Player b) {
        Player opponentOf(String player) {
            return a.name().equals(player) ? b : a;
        }
    }

    /**
     * Puts a player in the queue, pairing them if someone is already waiting.
     *
     * <p>No lock here any more. Matching is a single Redis script that pops a waiting
     * player or enqueues this one, and Redis runs it to completion before serving anyone
     * else — so the race that {@code synchronized} used to guard is now handled for every
     * instance at once, not just this one.
     */
    public void join(PlayerConnection player) {
        if (state.duelOf(player.player()) != null) {
            player.send(Map.of("type", "ERROR", "message", "You are already in a duel"));
            return;
        }

        String opponent = state.matchOrQueue(player.player());
        if (opponent == null) {
            player.send(Map.of("type", "QUEUED", "waiting", state.waiting()));
            log.info("{} queued ({} waiting)", player.player(), state.waiting());
            return;
        }

        startDuel(new Player(opponent, state.isAuthenticated(opponent)),
                  new Player(player.player(), player.isAuthenticated()));
    }

    private void startDuel(Player a, Player b) {
        JsonNode problem;
        try {
            problem = judge.randomProblem(minRating, maxRating);
        } catch (RuntimeException e) {
            log.error("Could not fetch a problem, returning both players to the queue", e);
            Map<String, Object> error = Map.of(
                    "type", "ERROR", "message", "Could not start a duel — the judge is unavailable");
            bus.send(a.name(), error);
            bus.send(b.name(), error);
            return;
        }

        String slug = problem.path("slug").asText();
        long id = duels.create(slug, a.name(), b.name());
        Duel duel = new Duel(id, slug, a.name(), b.name());

        owned.put(id, new LiveDuel(duel, a, b));
        state.duelStarted(id, a.name(), b.name(), bus.instanceId());

        JsonNode full = judge.problem(slug);
        sendMatchFound(a.name(), duel, b.name(), full);
        sendMatchFound(b.name(), duel, a.name(), full);

        log.info("Duel {} started on instance {}: {} vs {} on {}",
                id, bus.instanceId(), a.name(), b.name(), slug);
    }

    private void sendMatchFound(String to, Duel duel, String opponent, JsonNode problem) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "MATCH_FOUND");
        message.put("duelId", duel.id());
        message.put("opponent", opponent);
        message.put("problem", problem.path("problem"));
        message.put("examples", problem.path("examples"));
        bus.send(to, message);
    }

    /**
     * A submission from a player connected to this instance.
     *
     * <p>If this instance owns the duel it judges it. If not, it hands it to the instance
     * that does, and the verdict comes back over the bus. Either way the player sees
     * JUDGING immediately, from the instance holding their socket.
     */
    public void submit(PlayerConnection player, String language, String sourceCode) {
        Long duelId = state.duelOf(player.player());
        String owner = duelId == null ? null : state.ownerOf(duelId);

        if (owner == null) {
            player.send(Map.of("type", "ERROR", "message", "You are not in an active duel"));
            return;
        }

        player.send(Map.of("type", "JUDGING"));

        if (owner.equals(bus.instanceId())) {
            submit(player.player(), language, sourceCode);
        } else {
            bus.forwardSubmit(owner, player.player(), language, sourceCode);
        }
    }

    /**
     * A submission for a duel this instance owns — either from a local player, or
     * forwarded from the instance holding that player's socket.
     */
    @Override
    public void submit(String player, String language, String sourceCode) {
        Long duelId = state.duelOf(player);
        LiveDuel live = duelId == null ? null : owned.get(duelId);

        if (live == null || live.duel().state() == Duel.State.FINISHED) {
            bus.send(player, Map.of("type", "ERROR", "message", "You are not in an active duel"));
            return;
        }
        judging.submit(() -> judgeAttempt(live, player, language, sourceCode));
    }

    private void judgeAttempt(LiveDuel live, String player, String language, String sourceCode) {
        Duel duel = live.duel();
        JsonNode result;
        try {
            result = judge.judge(duel.problemSlug(), language, sourceCode, player);
        } catch (JudgeClient.JudgeUnavailableException e) {
            log.error("Judging failed for {} in duel {}", player, duel.id(), e);
            // The judge being down is our fault. Say so, and do not count the attempt.
            bus.send(player, Map.of("type", "ERROR",
                    "message", "The judge is unavailable — that attempt was not counted"));
            return;
        }

        String verdict = result.path("verdict").asText();
        int passed = result.path("testsPassed").asInt();
        int total = result.path("testsTotal").asInt();
        int atMs = duel.elapsedMs();

        duels.recordAttempt(duel.id(), player, verdict, passed, total,
                result.path("submissionId").isNull() ? null : result.path("submissionId").asLong(), atMs);

        Map<String, Object> own = new LinkedHashMap<>();
        own.put("type", "RESULT");
        own.put("verdict", verdict);
        own.put("testsPassed", passed);
        own.put("testsTotal", total);
        own.put("failureMessage", result.path("failureMessage").asText(null));
        own.put("judgedInMs", result.path("judgedInMs").asInt());
        bus.send(player, own);

        // The opponent sees that an attempt happened and how far it got — never the code.
        // That is the tension the game runs on: you can see them closing in on you.
        bus.send(live.opponentOf(player).name(), Map.of(
                "type", "OPPONENT_PROGRESS",
                "verdict", verdict,
                "testsPassed", passed,
                "testsTotal", total,
                "atMs", atMs));

        if ("ACCEPTED".equals(verdict)) {
            end(live, player, Duel.EndReason.SOLVED);
        }
    }

    /** A player disconnected from this instance. */
    public void leave(PlayerConnection player) {
        state.leaveQueue(player.player());

        Long duelId = state.duelOf(player.player());
        String owner = duelId == null ? null : state.ownerOf(duelId);
        if (owner == null) {
            return;
        }
        if (owner.equals(bus.instanceId())) {
            leave(player.player());
        } else {
            bus.forwardLeave(owner, player.player());
        }
    }

    /**
     * A player left a duel this instance owns. The other one wins — the only fair reading
     * of closing the tab while someone is racing you.
     */
    @Override
    public void leave(String player) {
        Long duelId = state.duelOf(player);
        LiveDuel live = duelId == null ? null : owned.get(duelId);
        if (live == null || live.duel().state() == Duel.State.FINISHED) {
            return;
        }
        end(live, live.opponentOf(player).name(), Duel.EndReason.FORFEIT);
    }

    /**
     * Ends a duel and tells both players.
     *
     * <p>{@link Duel#finish} is the gate: two correct submissions milliseconds apart on
     * different threads would otherwise both be declared the winner. It stays a plain
     * in-process lock because only the owning instance ever calls this, so there is only
     * ever one process racing with itself.
     */
    private void end(LiveDuel live, String winner, Duel.EndReason reason) {
        Duel duel = live.duel();
        if (!duel.finish(winner, reason)) {
            return;
        }

        duels.finish(duel.id(), winner, reason);
        owned.remove(duel.id());
        state.duelEnded(duel.id(), duel.playerA(), duel.playerB());

        for (Player player : new Player[]{live.a(), live.b()}) {
            bus.send(player.name(), Map.of(
                    "type", "MATCH_OVER",
                    "won", player.name().equals(winner),
                    "winner", winner == null ? "" : winner,
                    "reason", reason.name(),
                    "durationMs", duel.elapsedMs()));
        }
        // Only a duel between two signed-in players can move ratings. Sent after the
        // players have already been told the result, so a slow user-service never delays
        // the one message they are waiting for.
        if (winner != null && live.a().rated() && live.b().rated()) {
            ratings.report(duel.id(), winner, duel.opponentOf(winner));
        }

        log.info("Duel {} won by {} ({}) after {}ms",
                duel.id(), winner, reason, duel.elapsedMs());
    }

    /**
     * Ends duels that have outrun the clock.
     *
     * <p>Without this a duel where both players simply walk away lives in memory
     * forever: both stay marked as being in it, so neither can ever queue again,
     * and its row never gets an outcome.
     *
     * <p>Each instance sweeps only the duels it owns, so with several running the work
     * divides itself and no two instances ever try to end the same duel.
     *
     * <p>No winner, and therefore no rating change. Running out of time proves
     * nothing about who was better.
     */
    @Scheduled(fixedDelay = 30_000)
    void expireOverrunDuels() {
        for (LiveDuel live : owned.values()) {
            if (live.duel().elapsedMs() >= maxDurationMs) {
                log.info("Duel {} hit the {}-minute limit with no winner",
                        live.duel().id(), maxDurationMinutes);
                end(live, null, Duel.EndReason.ABANDONED);
            }
        }
    }

    /** Counts come from Redis, so they describe the whole cluster and not just this box. */
    public Map<String, Object> status() {
        return Map.of("waiting", state.waiting(), "activeDuels", state.activeDuels());
    }
}
