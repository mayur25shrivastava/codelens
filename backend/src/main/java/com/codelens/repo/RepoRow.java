package com.codelens.repo;

import java.time.OffsetDateTime;
import java.util.UUID;

public record RepoRow(
        UUID id,
        String url,
        String owner,
        String name,
        String defaultBranch,
        String lastIndexedCommitSha,
        String embeddingModel,
        String status,
        String errorMessage,
        int fileCount,
        int chunkCount,
        OffsetDateTime createdAt) {}
