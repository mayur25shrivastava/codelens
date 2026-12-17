package com.codelens.ingestion;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes pipeline progress to the job row. Failures to record progress never fail the indexing itself. */
final class JobProgress implements ProgressListener {

    private static final Logger log = LoggerFactory.getLogger(JobProgress.class);

    private final JobRepository jobs;
    private final UUID jobId;
    private Stage stage = Stage.CLONING;
    private int lastPct = -1;

    JobProgress(JobRepository jobs, UUID jobId) {
        this.jobs = jobs;
        this.jobId = jobId;
    }

    @Override
    public void stage(Stage next) {
        stage = next;
        write(0, 0, true);
    }

    @Override
    public void files(int done, int total) {
        write(done, total, false);
    }

    private void write(int done, int total, boolean force) {
        int pct = ProgressMapper.pct(stage, done, total);
        if (!force && pct == lastPct && done != total) {
            return; // nothing visible changed; skip the write
        }
        lastPct = pct;
        try {
            jobs.updateProgress(jobId, stage, pct, done, total);
        } catch (RuntimeException e) {
            log.warn("Could not record progress for job {}", jobId, e);
        }
    }
}
