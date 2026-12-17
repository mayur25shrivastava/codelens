package com.codelens.ingestion;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/** A repository checked out in a temp directory. Closing deletes the whole temp tree (symlinks are not followed). */
public record ClonedRepo(Path tempRoot, Path dir, String commitSha, String defaultBranch) implements AutoCloseable {

    @Override
    public void close() {
        try {
            Files.walkFileTree(tempRoot, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    file.toFile().setWritable(true);
                    Files.deleteIfExists(file); // for a symlink this removes the link, not its target
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                    Files.deleteIfExists(d);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // Best effort; a startup sweeper for leftovers is planned for Phase 5.
            org.slf4j.LoggerFactory.getLogger(ClonedRepo.class).warn("Could not fully delete {}: {}", tempRoot, e.getMessage());
        }
    }
}
