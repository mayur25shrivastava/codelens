package com.codelens.retrieval;

import java.util.List;

/**
 * What the retriever hands to the prompt builder. bestSimilarity is the best cosine similarity among the vector hits
 * (0 when there were none); the confidence gate uses it, since keyword hits have no similarity.
 */
public record RetrievalResult(List<RetrievedChunk> chunks, double bestSimilarity, String searchQuery) {}
