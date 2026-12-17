package com.codelens.ingestion;

/** Hard limits applied while scanning a cloned repository (docs/SECURITY.md T4). */
public record IngestionLimits(int maxFiles, long maxFileBytes, long maxIndexedBytes) {}
