package com.codelens.ingestion;

import java.time.Instant;
import java.util.UUID;

/** API shape for the indexing status of a repository (docs/API_SPEC.md). */
public record JobResponse(
        UUID jobId,
        String status,
        String stage,
        int progressPct,
        String mode,
        int attempt,
        int filesDone,
        int filesTotal,
        int filesUnchanged,
        int filesRemoved,
        String error,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {

    public static JobResponse from(JobRow j) {
        return new JobResponse(j.id(), j.status(), j.stage(), j.progressPct(), j.mode(), j.attempt(), j.filesDone(),
                j.filesTotal(), j.filesUnchanged(), j.filesRemoved(), j.error(),
                j.createdAt() == null ? null : j.createdAt().toInstant(),
                j.startedAt() == null ? null : j.startedAt().toInstant(),
                j.finishedAt() == null ? null : j.finishedAt().toInstant());
    }
}
