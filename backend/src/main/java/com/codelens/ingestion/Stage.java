package com.codelens.ingestion;

/** Coarse stages shown to the user. Chunking and embedding are interleaved per file, so they share EMBEDDING. */
public enum Stage {
    CLONING,
    SCANNING,
    EMBEDDING,
    FINALIZING
}
