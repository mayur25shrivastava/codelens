package com.codelens.ingestion;

import org.jobrunr.jobs.lambdas.JobRequest;
import org.jobrunr.jobs.lambdas.JobRequestHandler;

/**
 * What JobRunr stores in its queue: only the id of our own job row. Everything else (URL, force flag) is read from
 * the database when the job runs, so the queue payload stays tiny and never goes stale.
 */
public class IngestionJobRequest implements JobRequest {

    private String jobId;

    /** For JSON deserialisation. */
    public IngestionJobRequest() {}

    public IngestionJobRequest(String jobId) {
        this.jobId = jobId;
    }

    public String getJobId() {
        return jobId;
    }

    @Override
    public Class<? extends JobRequestHandler> getJobRequestHandler() {
        return IngestionJobHandler.class;
    }
}
