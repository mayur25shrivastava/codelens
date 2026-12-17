package com.codelens.testsupport;

import com.codelens.ingestion.ClonedRepo;
import com.codelens.ingestion.RepoCloner;
import com.codelens.repo.NormalizedRepoUrl;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the GitHub cloner with a copy of src/test/resources/fixtures/sample-repo (no network needed). */
@TestConfiguration
public class FixtureClonerConfig {

    /** Applied to the freshly copied checkout. Tests set and always reset these (try/finally). */
    public static volatile Consumer<Path> mutator;
    public static volatile String commitSha = "abc123";

    public static void reset() {
        mutator = null;
        commitSha = "abc123";
    }

    @Bean
    @Primary
    RepoCloner fixtureCloner() {
        return (NormalizedRepoUrl url) -> {
            try {
                Path tempRoot = Files.createTempDirectory("fixture-clone-");
                Path dir = tempRoot.resolve("repo");
                Path source = Path.of("src/test/resources/fixtures/sample-repo");
                try (Stream<Path> walk = Files.walk(source)) {
                    for (Path p : (Iterable<Path>) walk::iterator) {
                        Path target = dir.resolve(source.relativize(p).toString());
                        if (Files.isDirectory(p)) {
                            Files.createDirectories(target);
                        } else {
                            Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                }
                // Created here (not stored in the fixture) because .gitignore and packaging exclude .env/node_modules.
                Files.writeString(dir.resolve(".env"), "API_KEY=super-secret-value\n");
                Files.createDirectories(dir.resolve("node_modules/x"));
                Files.writeString(dir.resolve("node_modules/x/index.js"), "module.exports = 1;\n");
                Consumer<Path> change = mutator;
                if (change != null) {
                    change.accept(dir); // tests use this to simulate a new commit (or a failing clone)
                }
                return new ClonedRepo(tempRoot, dir, commitSha, "main");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
    }
}
