package com.codelens.ingestion;

import java.util.UUID;

/** Hands an ingestion job to the background worker. The job row must already be committed. */
public interface IngestionQueue {
    void enqueue(UUID jobId);
}
