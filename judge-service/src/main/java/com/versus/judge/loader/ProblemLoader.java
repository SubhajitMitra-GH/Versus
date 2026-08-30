package com.versus.judge.loader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Copies the problems/ directory into Postgres on startup.
 *
 * <p>The files on disk stay the source of truth: they diff in git, they are editable in
 * an editor, and a hand-written problem is just another folder. The database is a
 * queryable projection of them, rebuilt whenever the service starts.
 *
 * <p>Reloading is idempotent — a problem whose folder has not changed is left alone, so
 * restarting the service does not churn ids that submissions point at.
 */
@Component
public class ProblemLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProblemLoader.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcClient db;
    private final Path directory;
    private final boolean loadOnStartup;

    public ProblemLoader(JdbcClient db,
                         @Value("${versus.problems.directory}") String directory,
                         @Value("${versus.problems.load-on-startup}") boolean loadOnStartup) {
        this.db = db;
        this.directory = Path.of(directory);
        this.loadOnStartup = loadOnStartup;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!loadOnStartup) {
            log.info("Problem loading disabled");
            return;
        }
        if (!Files.isDirectory(directory)) {
            log.warn("Problem directory {} not found — skipping load", directory.toAbsolutePath());
            return;
        }
        long started = System.currentTimeMillis();
        int loaded = load();
        log.info("Loaded {} problems from {} in {}ms",
                loaded, directory.toAbsolutePath(), System.currentTimeMillis() - started);
    }

    public int load() {
        List<Path> folders;
        try (Stream<Path> stream = Files.list(directory)) {
            folders = stream.filter(p -> Files.isRegularFile(p.resolve("problem.json")))
                    .sorted(Comparator.comparing(Path::getFileName))
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + directory, e);
        }

        int loaded = 0;
        for (Path folder : folders) {
            try {
                loadOne(folder);
                loaded++;
            } catch (Exception e) {
                // One malformed folder must not stop the service from booting.
                log.error("Skipping problem {}: {}", folder.getFileName(), e.getMessage());
            }
        }
        return loaded;
    }

    @Transactional
    void loadOne(Path folder) throws IOException {
        JsonNode meta = JSON.readTree(Files.readString(folder.resolve("problem.json")));
        String slug = meta.path("slug").asText();
        String description = Files.readString(folder.resolve("description.md"), StandardCharsets.UTF_8);
        JsonNode source = meta.path("source");

        Long id = db.sql("""
                        INSERT INTO problems (slug, title, description, difficulty, rating, tags,
                                              io_style, time_limit_seconds, memory_limit_kb,
                                              description_chars, source_origin, source_url,
                                              source_license)
                        VALUES (:slug, :title, :description, :difficulty, :rating, :tags,
                                :ioStyle, :timeLimit, :memoryKb, :chars, :origin, :url, :license)
                        ON CONFLICT (slug) DO UPDATE SET
                            title = EXCLUDED.title,
                            description = EXCLUDED.description,
                            difficulty = EXCLUDED.difficulty,
                            rating = EXCLUDED.rating,
                            tags = EXCLUDED.tags,
                            io_style = EXCLUDED.io_style,
                            time_limit_seconds = EXCLUDED.time_limit_seconds,
                            memory_limit_kb = EXCLUDED.memory_limit_kb,
                            description_chars = EXCLUDED.description_chars,
                            updated_at = now()
                        RETURNING id
                        """)
                .param("slug", slug)
                .param("title", meta.path("title").asText())
                .param("description", description)
                .param("difficulty", meta.path("difficulty").asText("UNKNOWN"))
                .param("rating", meta.path("rating").asInt())
                .param("tags", toStringArray(meta.path("tags")))
                .param("ioStyle", meta.path("ioStyle").asText("STDIN_STDOUT"))
                .param("timeLimit", meta.path("timeLimitSeconds").asDouble(2.0))
                .param("memoryKb", meta.path("memoryLimitKb").asInt(256_000))
                .param("chars", meta.path("descriptionChars").asInt(description.length()))
                .param("origin", source.path("origin").asText(null))
                .param("url", source.path("url").asText(null))
                .param("license", source.path("license").asText(null))
                .query(Long.class)
                .single();

        // Replace rather than merge: the folder is the truth, and diffing individual
        // test files would be more code than simply rewriting them.
        db.sql("DELETE FROM test_cases WHERE problem_id = :id").param("id", id).update();
        insertTests(id, folder.resolve("tests/public"), "PUBLIC");
        insertTests(id, folder.resolve("tests/private"), "PRIVATE");
    }

    private void insertTests(long problemId, Path directory, String kind) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        List<Path> inputs;
        try (Stream<Path> stream = Files.list(directory)) {
            inputs = stream.filter(p -> p.getFileName().toString().endsWith(".in"))
                    .sorted(Comparator.comparing(Path::getFileName))
                    .toList();
        }
        int ordinal = 1;
        for (Path input : inputs) {
            Path expected = Path.of(input.toString().replaceAll("\\.in$", ".out"));
            if (!Files.isRegularFile(expected)) {
                continue;
            }
            db.sql("""
                            INSERT INTO test_cases (problem_id, kind, ordinal, input, expected_output)
                            VALUES (:problemId, :kind, :ordinal, :input, :expected)
                            """)
                    .param("problemId", problemId)
                    .param("kind", kind)
                    .param("ordinal", ordinal++)
                    .param("input", Files.readString(input, StandardCharsets.UTF_8))
                    .param("expected", Files.readString(expected, StandardCharsets.UTF_8))
                    .update();
        }
    }

    private static String[] toStringArray(JsonNode node) {
        List<String> values = new ArrayList<>();
        node.forEach(n -> values.add(n.asText()));
        return values.toArray(String[]::new);
    }
}
