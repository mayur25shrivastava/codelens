package com.codelens.eval;

import com.codelens.common.error.CodeLensException;
import com.codelens.ingestion.ClonedRepo;
import com.codelens.ingestion.RepoCloner;
import com.codelens.repo.NormalizedRepoUrl;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import org.eclipse.jgit.api.Git;

/**
 * Eval-only {@link RepoCloner}: copies the working tree of an already checked-out local repository (without .git) so a
 * run indexes exactly the pinned commit. The normal cloner is shallow and cannot pin a SHA. Not a Spring bean.
 */
final class LocalDirCloner implements RepoCloner {

    private final Path source;
    private final String commitSha;

    LocalDirCloner(Path source, String commitSha) {
        this.source = source;
        this.commitSha = commitSha;
    }

    /** Resolves HEAD of a local git checkout; fails clearly if the folder is not one. */
    static String headSha(Path dir) {
        try (Git git = Git.open(dir.toFile())) {
            var head = git.getRepository().resolve("HEAD");
            if (head == null) {
                throw new IllegalStateException(dir + " has no commits");
            }
            return head.getName();
        } catch (IOException e) {
            throw new IllegalStateException(dir + " is not a git checkout: " + e.getMessage(), e);
        }
    }

    static boolean isClean(Path dir) {
        try (Git git = Git.open(dir.toFile())) {
            return git.status().call().isClean();
        } catch (Exception e) {
            throw new IllegalStateException("Could not read git status of " + dir + ": " + e.getMessage(), e);
        }
    }

    @Override
    public ClonedRepo clone(NormalizedRepoUrl url) {
        try {
            Path tempRoot = Files.createTempDirectory("codelens-eval-");
            Path dir = tempRoot.resolve("repo");
            Files.createDirectories(dir);
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) throws IOException {
                    if (d.getFileName() != null && d.getFileName().toString().equals(".git")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    Files.createDirectories(dir.resolve(source.relativize(d).toString()));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) throws IOException {
                    if (attrs.isRegularFile()) { // symlinks and specials are not copied
                        Files.copy(f, dir.resolve(source.relativize(f).toString()));
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            return new ClonedRepo(tempRoot, dir, commitSha, "eval");
        } catch (IOException e) {
            throw new CodeLensException(500, "EVAL_COPY_FAILED", "Could not copy " + source + ": " + e.getMessage());
        }
    }
}
