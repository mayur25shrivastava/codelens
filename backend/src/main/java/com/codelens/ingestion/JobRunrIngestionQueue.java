package com.codelens.ingestion;

import java.util.UUID;
import org.jobrunr.scheduling.JobRequestScheduler;
import org.springframework.stereotype.Component;

@Component
class JobRunrIngestionQueue implements IngestionQueue {

    private final JobRequestScheduler scheduler;

    JobRunrIngestionQueue(JobRequestScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public void enqueue(UUID jobId) {
        scheduler.enqueue(new IngestionJobRequest(jobId.toString()));
    }
}
