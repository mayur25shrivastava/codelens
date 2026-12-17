package com.codelens.retrieval;

import java.util.UUID;

/** A chunk returned by search. similarity is cosine similarity (1 = identical direction). Lines are 1-based. */
public record RetrievedChunk(
        UUID chunkId, String path, int startLine, int endLine, String symbolName, String content, double similarity) {

    public RetrievedChunk withContent(String newContent, int newEndLine) {
        return new RetrievedChunk(chunkId, path, startLine, newEndLine, symbolName, newContent, similarity);
    }
}
