package com.codelens.ingestion;

import java.time.OffsetDateTime;
import java.util.UUID;

public record JobRow(
        UUID id,
        UUID repoId,
        String status,
        String stage,
        int progressPct,
        boolean force,
        String mode,
        int attempt,
        int filesTotal,
        int filesDone,
        int filesUnchanged,
        int filesRemoved,
        String error,
        OffsetDateTime createdAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt) {

    public boolean terminal() {
        return "SUCCEEDED".equals(status) || "FAILED".equals(status);
    }
}
