package com.codelens.ingestion;

import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.ApiException;
import com.codelens.common.error.CodeLensException;
import com.codelens.repo.NormalizedRepoUrl;
import com.codelens.repo.RepoRepository;
import com.codelens.repo.RepoRow;
import com.codelens.repo.RepoUrlValidator;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import com.codelens.observability.AppMetrics;
import com.codelens.usage.QuotaService;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registers repositories and queues indexing jobs. Indexing itself runs on a JobRunr worker via {@link #execute}.
 * The request returns as soon as the job row is committed and queued.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    public record Submitted(RepoRow repo, JobRow job) {}

    private final RepoRepository repos;
    private final JobRepository jobs;
    private final IngestionPipeline pipeline;
    private final IngestionQueue queue;
    private final TransactionTemplate tx;
    private final int maxActiveJobsPerUser;
    private final QuotaService quotas;
    private final AppMetrics metrics;

    public IngestionService(RepoRepository repos, JobRepository jobs, IngestionPipeline pipeline, IngestionQueue queue,
                            TransactionTemplate tx, CodeLensProperties props, QuotaService quotas, AppMetrics metrics) {
        this.quotas = quotas;
        this.metrics = metrics;
        this.repos = repos;
        this.jobs = jobs;
        this.pipeline = pipeline;
        this.queue = queue;
        this.tx = tx;
        this.maxActiveJobsPerUser = props.ingestion().maxActiveJobsPerUser();
    }

    public Submitted submit(UUID userId, String rawUrl) {
        NormalizedRepoUrl url = RepoUrlValidator.validate(rawUrl);

        Optional<RepoRow> existing = repos.findByUserAndUrl(userId, url.url());
        if (existing.isPresent()) {
            RepoRow row = existing.get();
            if (!"FAILED".equals(row.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "REPO_EXISTS",
                        "This repository is already registered (id " + row.id() + ").");
            }
            repos.deleteForUser(userId, row.id()); // retry of a failed attempt starts clean
        }
        quotas.checkCanAddRepo(userId);
        requireCapacity(userId);

        UUID[] ids = new UUID[2];
        try {
            tx.executeWithoutResult(s -> {
                ids[0] = repos.insertPending(userId, url);
                ids[1] = jobs.insertQueued(ids[0], false);
            });
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "REPO_EXISTS", "This repository is already registered.");
        }
        enqueueOrFail(ids[1], ids[0], true);
        return new Submitted(repos.findForUser(userId, ids[0]).orElseThrow(), jobs.findById(ids[1]).orElseThrow());
    }

    /** Re-index a repository. Without force, only new/changed/removed files are processed when that is safe. */
    public Submitted reindex(UUID userId, UUID repoId, boolean force) {
        RepoRow repo = repos.findForUser(userId, repoId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Repository not found."));
        requireCapacity(userId);
        UUID jobId;
        try {
            jobId = jobs.insertQueued(repo.id(), force);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "JOB_ACTIVE", "This repository is already being indexed.");
        }
        enqueueOrFail(jobId, repo.id(), false);
        return new Submitted(repos.findForUser(userId, repoId).orElseThrow(), jobs.findById(jobId).orElseThrow());
    }

    public Optional<JobRow> latestJob(UUID userId, UUID repoId) {
        RepoRow repo = repos.findForUser(userId, repoId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Repository not found."));
        return jobs.latestForRepo(repo.id());
    }

    private void requireCapacity(UUID userId) {
        if (jobs.countActiveForUser(userId) >= maxActiveJobsPerUser) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many repositories are being indexed right now. Try again shortly.");
        }
    }

    private void enqueueOrFail(UUID jobId, UUID repoId, boolean newRepo) {
        try {
            queue.enqueue(jobId);
        } catch (RuntimeException e) {
            log.error("Could not queue job {}", jobId, e);
            jobs.markFailed(jobId, "Could not queue the indexing job.");
            if (newRepo) {
                repos.markFailed(repoId, "Could not queue the indexing job.");
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                    "Could not queue the indexing job. Try again shortly.");
        }
    }

    /** Called by the JobRunr worker. Records every outcome on the job row; never throws for indexing problems. */
    public void execute(UUID jobId) {
        Optional<JobRow> maybeJob = jobs.findById(jobId);
        if (maybeJob.isEmpty()) {
            return; // repository (and its jobs) deleted while queued
        }
        JobRow job = maybeJob.get();
        if (job.terminal()) {
            return; // already handled (duplicate delivery)
        }
        Optional<RepoRow> maybeRepo = repos.findById(job.repoId());
        if (maybeRepo.isEmpty()) {
            return;
        }
        RepoRow repo = maybeRepo.get();
        jobs.markRunning(jobId);
        long started = System.nanoTime();
        try {
            NormalizedRepoUrl url = RepoUrlValidator.validate(repo.url()); // the stored URL is re-checked, not trusted
            IngestionPipeline.Result r = pipeline.run(repo.id(), url, job.force(), new JobProgress(jobs, jobId),
                    mode -> jobs.setMode(jobId, mode));
            jobs.markSucceeded(jobId, r.filesUnchanged(), r.filesRemoved());
            metrics.ingestionJob("succeeded", r.incremental() ? "incremental" : "full");
        } catch (CodeLensException e) {
            jobs.markFailed(jobId, e.getMessage());
            metrics.ingestionJob("failed", "unknown");
        } catch (RuntimeException e) {
            log.error("Job {} failed unexpectedly", jobId, e);
            jobs.markFailed(jobId, "Indexing failed unexpectedly.");
            metrics.ingestionJob("failed", "unknown");
        } finally {
            metrics.ingestionTime(System.nanoTime() - started);
        }
    }
}
