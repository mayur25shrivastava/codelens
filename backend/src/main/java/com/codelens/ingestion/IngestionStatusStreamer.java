package com.codelens.ingestion;

import com.codelens.common.web.SseSender;
import com.codelens.repo.RepoRepository;
import com.codelens.repo.RepoRow;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Streams indexing progress as SSE by polling the job row once a second (cheap: one indexed row) until the job
 * finishes. Polling the database instead of in-process callbacks means it works with any number of app instances
 * and after a restart. The caller must already have checked that the repository belongs to the user.
 */
@Component
public class IngestionStatusStreamer {

    private static final Logger log = LoggerFactory.getLogger(IngestionStatusStreamer.class);
    private static final long POLL_MS = 1000;
    private static final long TIMEOUT_MS = 10 * 60 * 1000L;

    private final JobRepository jobs;
    private final RepoRepository repos;
    private final ExecutorService executor;
    private final ScheduledExecutorService heartbeat;
    private final ObjectMapper json;

    public IngestionStatusStreamer(JobRepository jobs, RepoRepository repos,
                                   @Qualifier("streamExecutor") ExecutorService executor,
                                   @Qualifier("sseHeartbeat") ScheduledExecutorService heartbeat, ObjectMapper json) {
        this.jobs = jobs;
        this.repos = repos;
        this.executor = executor;
        this.heartbeat = heartbeat;
        this.json = json;
    }

    public SseEmitter stream(UUID repoId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        SseSender out = new SseSender(emitter, json);
        emitter.onCompletion(out::markClosed);
        emitter.onTimeout(out::markClosed);
        emitter.onError(t -> out.markClosed());
        ScheduledFuture<?> ping = heartbeat.scheduleAtFixedRate(out::ping, 15, 15, TimeUnit.SECONDS);
        try {
            executor.execute(() -> {
                try {
                    loop(repoId, out);
                } finally {
                    ping.cancel(false);
                    out.complete();
                }
            });
        } catch (RejectedExecutionException e) {
            ping.cancel(false);
            throw e;
        }
        return emitter;
    }

    private void loop(UUID repoId, SseSender out) {
        String last = null;
        try {
            while (!out.isClosed()) {
                Optional<RepoRow> repo = repos.findById(repoId);
                if (repo.isEmpty()) {
                    out.send("error", error("NOT_FOUND", "Repository not found."));
                    return;
                }
                Optional<JobRow> job = jobs.latestForRepo(repoId);
                if (job.isEmpty()) {
                    // Nothing was ever queued (e.g. a repository from before Phase 5): report its state once.
                    if ("READY".equals(repo.get().status())) {
                        out.send("done", donePayload(repo.get(), null));
                    } else {
                        out.send("error", error("INDEXING_FAILED", "No indexing job found for this repository."));
                    }
                    return;
                }
                JobRow j = job.get();
                String key = j.status() + '|' + j.stage() + '|' + j.progressPct() + '|' + j.filesDone() + '|' + j.filesTotal();
                if (!key.equals(last)) {
                    out.send("progress", progressPayload(j));
                    last = key;
                }
                if (j.terminal()) {
                    if ("SUCCEEDED".equals(j.status())) {
                        out.send("done", donePayload(repo.get(), j));
                    } else {
                        out.send("error", error("INDEXING_FAILED", j.error() == null ? "Indexing failed." : j.error()));
                    }
                    return;
                }
                Thread.sleep(POLL_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.error("Status stream for repo {} failed", repoId, e);
            out.send("error", error("INTERNAL_ERROR", "Could not read the indexing status."));
        }
    }

    private static Map<String, Object> progressPayload(JobRow j) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", j.status());
        m.put("stage", j.stage());
        m.put("progressPct", j.progressPct());
        m.put("filesDone", j.filesDone());
        m.put("filesTotal", j.filesTotal());
        m.put("mode", j.mode());
        return m;
    }

    private static Map<String, Object> donePayload(RepoRow repo, JobRow j) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", repo.status());
        m.put("fileCount", repo.fileCount());
        m.put("chunkCount", repo.chunkCount());
        m.put("mode", j == null ? null : j.mode());
        m.put("filesIndexed", j == null ? null : j.filesTotal());
        m.put("filesUnchanged", j == null ? null : j.filesUnchanged());
        m.put("filesRemoved", j == null ? null : j.filesRemoved());
        return m;
    }

    private static Map<String, Object> error(String code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message);
        return m;
    }
}
