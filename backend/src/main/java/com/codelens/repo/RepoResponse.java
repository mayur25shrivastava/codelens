package com.codelens.repo;

import java.time.Instant;
import java.util.UUID;

/** API shape for a repository (docs/API_SPEC.md). */
public record RepoResponse(
        UUID id,
        String url,
        String owner,
        String name,
        String defaultBranch,
        String status,
        String lastIndexedCommitSha,
        int fileCount,
        int chunkCount,
        String errorMessage,
        Instant createdAt) {

    public static RepoResponse from(RepoRow r) {
        return new RepoResponse(r.id(), r.url(), r.owner(), r.name(), r.defaultBranch(), r.status(),
                r.lastIndexedCommitSha(), r.fileCount(), r.chunkCount(), r.errorMessage(),
                r.createdAt() == null ? null : r.createdAt().toInstant());
    }
}
