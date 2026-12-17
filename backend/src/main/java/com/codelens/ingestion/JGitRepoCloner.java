package com.codelens.ingestion;

import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.CodeLensException;
import com.codelens.common.error.InvalidRepoUrlException;
import com.codelens.repo.NormalizedRepoUrl;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.JGitInternalException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.springframework.stereotype.Component;

/**
 * Shallow clone (depth=1) of a validated GitHub URL. The URL passed to git is rebuilt from validated
 * owner/name, never taken from user input. A wall-clock deadline cancels the clone via the progress monitor.
 */
@Component
public class JGitRepoCloner implements RepoCloner {

    private final int timeoutSeconds;

    public JGitRepoCloner(CodeLensProperties props) {
        this.timeoutSeconds = props.ingestion().cloneTimeoutSeconds();
    }

    @Override
    public ClonedRepo clone(NormalizedRepoUrl url) {
        Path tempRoot = null;
        try {
            tempRoot = Files.createTempDirectory("codelens-clone-");
            Path dir = tempRoot.resolve("repo");
            long deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000L;
            AtomicBoolean timedOut = new AtomicBoolean();
            // Newer JGit versions make NullProgressMonitor's constructor private, so implement the interface directly.
            ProgressMonitor monitor = new ProgressMonitor() {
                @Override
                public void start(int totalTasks) {}

                @Override
                public void beginTask(String title, int totalWork) {}

                @Override
                public void update(int completed) {}

                @Override
                public void endTask() {}

                // Not @Override on purpose: present as a default method in newer JGit, absent in older ones.
                public void showDuration(boolean enabled) {}

                @Override
                public boolean isCancelled() {
                    if (System.nanoTime() > deadline) {
                        timedOut.set(true);
                    }
                    return timedOut.get();
                }
            };
            try (Git git = Git.cloneRepository()
                    .setURI(url.cloneUrl())
                    .setDirectory(dir.toFile())
                    .setDepth(1)
                    .setCloneAllBranches(false)
                    .setTimeout(timeoutSeconds)
                    .setProgressMonitor(monitor)
                    .call()) {
                String sha = git.getRepository().resolve("HEAD").getName();
                String branch = git.getRepository().getBranch();
                return new ClonedRepo(tempRoot, dir, sha, branch);
            } catch (TransportException e) {
                cleanup(tempRoot);
                if (timedOut.get()) {
                    throw new CodeLensException(504, "CLONE_TIMEOUT", "Cloning took longer than " + timeoutSeconds + " seconds.");
                }
                throw new InvalidRepoUrlException("Repository not found, not public, or GitHub is unreachable.");
            } catch (GitAPIException | JGitInternalException e) {
                cleanup(tempRoot);
                if (timedOut.get()) {
                    throw new CodeLensException(504, "CLONE_TIMEOUT", "Cloning took longer than " + timeoutSeconds + " seconds.");
                }
                throw new CodeLensException(502, "CLONE_FAILED", "Could not clone the repository.");
            }
        } catch (IOException e) {
            cleanup(tempRoot);
            throw new CodeLensException(500, "INTERNAL_ERROR", "Could not prepare a temporary directory.");
        }
    }

    private static void cleanup(Path tempRoot) {
        if (tempRoot != null) {
            new ClonedRepo(tempRoot, tempRoot, "", "").close();
        }
    }
}