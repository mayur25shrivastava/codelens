package com.codelens.ingestion;

import java.util.UUID;
import org.jobrunr.jobs.lambdas.JobRequestHandler;
import org.springframework.stereotype.Component;

/**
 * Runs on a JobRunr worker. It never throws for indexing problems: those are recorded on our job row and the repo,
 * and the user re-indexes explicitly. Letting the exception escape would make JobRunr retry automatically and re-run
 * a slow, possibly paid, embedding job without anyone asking.
 */
@Component
public class IngestionJobHandler implements JobRequestHandler<IngestionJobRequest> {

    private final IngestionService service;

    public IngestionJobHandler(IngestionService service) {
        this.service = service;
    }

    @Override
    public void run(IngestionJobRequest request) {
        service.execute(UUID.fromString(request.getJobId()));
    }
}
