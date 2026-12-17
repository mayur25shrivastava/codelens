package com.codelens.ingestion;

/** A file accepted for indexing. {@code path} always uses forward slashes and is relative to the repo root. */
public record ScannedFile(String path, String language, String content, String contentHash, long sizeBytes) {}
