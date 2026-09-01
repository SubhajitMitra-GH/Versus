package com.versus.duel;

import com.fasterxml.jackson.databind.JsonNode;
import com.versus.duel.domain.Duel;
import com.versus.duel.domain.DuelRepository;
import com.versus.duel.net.JudgeClient;
import com.versus.duel.net.PlayerConnection;
import com.versus.duel.net.RatingReporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Matchmaking and the duel state machine. This is the product.
 *
 * <p>Two players wait, get paired on the same problem, and race. The first correct answer
 * wins. While they work, each sees the other's attempts land — not their code, only
 * whether it passed and how far it got.
 *
 * <h2>Why state is in memory</h2>
 * A duel lives for minutes and every transition is pushed to two live sockets. Persisting
 * each step would add database latency to the one thing that has to feel immediate. The
 * database records outcomes and attempts, which is what history and ratings need.
 *
 * <p>The cost is that duels do not survive a restart, and a second instance of this
 * service would not see the first one's queue. Both become real at step 6 — the fix is
 * Redis for the queue and for match state, which is why Redis is already in the compose
 * file.
 */
@Service
public class DuelService {

    private static final Logger log = LoggerFactory.getLogger(DuelService.class);

    private final JudgeClient judge;
    private final DuelRepository duels;
    private final RatingReporter ratings;
    private final int minRating;
    private final int maxRating;
    private final long maxDurationMs;
    private final int maxDurationMinutes;

    /** Players waiting for an opponent. FIFO — longest wait gets matched first. */
    private final Deque<PlayerConnection> queue = new ArrayDeque<>();

    /** Live duels by id, and the duel each player is currently in. */
    private final Map<Long, LiveDuel> active = new ConcurrentHashMap<>();
    private final Map<String, Long> playerDuels = new ConcurrentHashMap<>();

    /**
     * Judging takes 0.6-5s. Doing it on the WebSocket thread would freeze that player's
     * connection — including the messages telling them their opponent just won.
     */
    private final ExecutorService judging = Executors.newFixedThreadPool(8);

    public DuelService(JudgeClient judge,
                       DuelRepository duels,
                       RatingReporter ratings,
                       @Value("${versus.duel.min-rating}") int minRating,
                       @Value("${versus.duel.max-rating}") int maxRating,
                       @Value("${versus.duel.max-duration-minutes}") int maxDurationMinutes) {
        this.judge = judge;
        this.duels = duels;
        this.ratings = ratings;
        this.minRating = minRating;
        this.maxRating = maxRating;
        this.maxDurationMinutes = maxDurationMinutes;
        this.maxDurationMs = maxDurationMinutes * 60_000L;
    }

    /** A live duel plus its two open sockets. */
    private record LiveDuel(Duel duel, PlayerConnection a, PlayerConnection b) {
        PlayerConnection connectionFor(String player) {
            return a.player().equals(player) ? a : b;
        }

        PlayerConnection opponentConnectionOf(String player) {
            return a.player().equals(player) ? b : a;
        }
    }

    /**
     * Puts a player in the queue, pairing them if someone is already waiting.
     *
     * <p>Synchronized on the queue: two players can arrive on different threads at the
     * same instant, and without this both could be told they are waiting while each is
     * the other's match.
     */
    public void join(PlayerConnection player) {
        if (playerDuels.containsKey(player.player())) {
            player.send(Map.of("type", "ERROR", "message", "You are already in a duel"));
            return;
        }

        PlayerConnection opponent = null;
        synchronized (queue) {
            queue.removeIf(waiting -> waiting.player().equals(player.player()));
            while (!queue.isEmpty() && !queue.peek().isOpen()) {
                queue.poll();       // drop players who closed the tab while waiting
            }
            if (queue.isEmpty()) {
                queue.add(player);
                player.send(Map.of("type", "QUEUED", "waiting", queue.size()));
                log.info("{} queued ({} waiting)", player.player(), queue.size());
                return;
            }
            opponent = queue.poll();
        }
        startDuel(opponent, player);
    }

    private void startDuel(PlayerConnection a, PlayerConnection b) {
        JsonNode problem;
        try {
            problem = judge.randomProblem(minRating, maxRating);
        } catch (RuntimeException e) {
            log.error("Could not fetch a problem, returning both players to the queue", e);
            Map<String, Object> error = Map.of(
                    "type", "ERROR", "message", "Could not start a duel — the judge is unavailable");
            a.send(error);
            b.send(error);
            return;
        }

        String slug = problem.path("slug").asText();
        long id = duels.create(slug, a.player(), b.player());
        Duel duel = new Duel(id, slug, a.player(), b.player());

        active.put(id, new LiveDuel(duel, a, b));
        playerDuels.put(a.player(), id);
        playerDuels.put(b.player(), id);

        JsonNode full = judge.problem(slug);
        sendMatchFound(a, duel, b.player(), full);
        sendMatchFound(b, duel, a.player(), full);

        log.info("Duel {} started: {} vs {} on {}", id, a.player(), b.player(), slug);
    }

    private void sendMatchFound(PlayerConnection to, Duel duel, String opponent, JsonNode problem) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "MATCH_FOUND");
        message.put("duelId", duel.id());
        message.put("opponent", opponent);
        message.put("problem", problem.path("problem"));
        message.put("examples", problem.path("examples"));
        to.send(message);
    }

    /**
     * Judges an attempt and, if it is correct, ends the duel.
     *
     * <p>Runs off the socket thread — judging is slow, and a blocked socket cannot deliver
     * the very messages this player needs.
     */
    public void submit(PlayerConnection player, String language, String sourceCode) {
        Long duelId = playerDuels.get(player.player());
        LiveDuel live = duelId == null ? null : active.get(duelId);

        if (live == null || live.duel().state() == Duel.State.FINISHED) {
            player.send(Map.of("type", "ERROR", "message", "You are not in an active duel"));
            return;
        }

        player.send(Map.of("type", "JUDGING"));
        judging.submit(() -> judgeAttempt(live, player, language, sourceCode));
    }

    private void judgeAttempt(LiveDuel live, PlayerConnection player,
                              String language, String sourceCode) {
        Duel duel = live.duel();
        JsonNode result;
        try {
            result = judge.judge(duel.problemSlug(), language, sourceCode, player.player());
        } catch (JudgeClient.JudgeUnavailableException e) {
            log.error("Judging failed for {} in duel {}", player.player(), duel.id(), e);
            // The judge being down is our fault. Say so, and do not count the attempt.
            player.send(Map.of("type", "ERROR",
                    "message", "The judge is unavailable — that attempt was not counted"));
            return;
        }

        String verdict = result.path("verdict").asText();
        int passed = result.path("testsPassed").asInt();
        int total = result.path("testsTotal").asInt();
        int atMs = duel.elapsedMs();

        duels.recordAttempt(duel.id(), player.player(), verdict, passed, total,
                result.path("submissionId").isNull() ? null : result.path("submissionId").asLong(), atMs);

        Map<String, Object> own = new LinkedHashMap<>();
        own.put("type", "RESULT");
        own.put("verdict", verdict);
        own.put("testsPassed", passed);
        own.put("testsTotal", total);
        own.put("failureMessage", result.path("failureMessage").asText(null));
        own.put("judgedInMs", result.path("judgedInMs").asInt());
        player.send(own);

        // The opponent sees that an attempt happened and how far it got — never the code.
        // That is the tension the game runs on: you can see them closing in on you.
        live.opponentConnectionOf(player.player()).send(Map.of(
                "type", "OPPONENT_PROGRESS",
                "verdict", verdict,
                "testsPassed", passed,
                "testsTotal", total,
                "atMs", atMs));

        if ("ACCEPTED".equals(verdict)) {
            end(live, player.player(), Duel.EndReason.SOLVED);
        }
    }

    /** A player disconnected. If their duel is still running, the other one wins. */
    public void leave(PlayerConnection player) {
        synchronized (queue) {
            queue.removeIf(waiting -> waiting.player().equals(player.player()));
        }

        Long duelId = playerDuels.get(player.player());
        LiveDuel live = duelId == null ? null : active.get(duelId);
        if (live == null || live.duel().state() == Duel.State.FINISHED) {
            playerDuels.remove(player.player());
            return;
        }
        end(live, live.duel().opponentOf(player.player()), Duel.EndReason.FORFEIT);
    }

    /**
     * Ends a duel and tells both players.
     *
     * <p>{@link Duel#finish} is the gate: two correct submissions milliseconds apart on
     * different threads would otherwise both be declared the winner.
     */
    private void end(LiveDuel live, String winner, Duel.EndReason reason) {
        Duel duel = live.duel();
        if (!duel.finish(winner, reason)) {
            return;
        }

        duels.finish(duel.id(), winner, reason);
        active.remove(duel.id());
        playerDuels.remove(duel.playerA());
        playerDuels.remove(duel.playerB());

        for (PlayerConnection connection : new PlayerConnection[]{live.a(), live.b()}) {
            connection.send(Map.of(
                    "type", "MATCH_OVER",
                    "won", connection.player().equals(winner),
                    "winner", winner == null ? "" : winner,
                    "reason", reason.name(),
                    "durationMs", duel.elapsedMs()));
        }
        // Only a duel between two signed-in players can move ratings. Sent after the
        // players have already been told the result, so a slow user-service never delays
        // the one message they are waiting for.
        if (winner != null && live.a().isAuthenticated() && live.b().isAuthenticated()) {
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
     * <p>A periodic sweep rather than a timer per duel. One thread reading a map
     * beats thousands of scheduled futures that all have to be cancelled on the
     * normal path — and thirty seconds of imprecision against an hour-long limit
     * costs nothing.
     *
     * <p>Ending is safe to race: {@link Duel#finish} is the same gate that stops
     * two simultaneous correct answers both winning, so a duel solved in the
     * instant this sweep runs still ends as SOLVED, not ABANDONED.
     *
     * <p>No winner, and therefore no rating change. Running out of time proves
     * nothing about who was better.
     */
    @Scheduled(fixedDelay = 30_000)
    void expireOverrunDuels() {
        for (LiveDuel live : active.values()) {
            if (live.duel().elapsedMs() >= maxDurationMs) {
                log.info("Duel {} hit the {}-minute limit with no winner",
                        live.duel().id(), maxDurationMinutes);
                end(live, null, Duel.EndReason.ABANDONED);
            }
        }
    }

    public Map<String, Object> status() {
        synchronized (queue) {
            return Map.of("waiting", queue.size(), "activeDuels", active.size());
        }
    }
}
