package com.codelens.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Splits work into provider-sized batches, retries transient failures with exponential backoff,
 * and validates what comes back (count, dimension, finite values).
 */
public final class EmbeddingBatcher {

    private static final long BASE_BACKOFF_MS = 500;
    private static final long MAX_BACKOFF_MS = 8_000;

    private final EmbeddingService service;
    private final int batchSize;
    private final int maxRetries;
    private final LongConsumer sleeper;

    public EmbeddingBatcher(EmbeddingService service, int batchSize, int maxRetries) {
        this(service, batchSize, maxRetries, EmbeddingBatcher::sleepQuietly);
    }

    /** Test constructor: inject a no-op sleeper. */
    public EmbeddingBatcher(EmbeddingService service, int batchSize, int maxRetries, LongConsumer sleeper) {
        if (batchSize < 1 || maxRetries < 0) {
            throw new IllegalArgumentException("batchSize must be >= 1 and maxRetries >= 0");
        }
        this.service = service;
        this.batchSize = batchSize;
        this.maxRetries = maxRetries;
        this.sleeper = sleeper;
    }

    public String modelName() {
        return service.modelName();
    }

    public List<float[]> embedAll(List<String> texts) {
        List<float[]> out = new ArrayList<>(texts.size());
        for (int from = 0; from < texts.size(); from += batchSize) {
            List<String> batch = texts.subList(from, Math.min(texts.size(), from + batchSize));
            out.addAll(embedWithRetry(batch));
        }
        return out;
    }

    private List<float[]> embedWithRetry(List<String> batch) {
        int attempt = 0;
        while (true) {
            try {
                List<float[]> vectors = service.embed(batch);
                validate(batch.size(), vectors);
                return vectors;
            } catch (EmbeddingProviderException e) {
                if (!e.retryable() || attempt >= maxRetries) {
                    throw e;
                }
                sleeper.accept(Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS << attempt));
                attempt++;
            }
        }
    }

    private void validate(int expected, List<float[]> vectors) {
        if (vectors == null || vectors.size() != expected) {
            throw new EmbeddingProviderException(false, "Embedding provider returned an unexpected number of vectors.");
        }
        for (float[] v : vectors) {
            if (v == null || v.length != service.dimensions()) {
                throw new EmbeddingProviderException(false,
                        "Embedding dimension mismatch: expected " + service.dimensions() + ". "
                                + "Check codelens.embedding.dimensions against the model (docs/DATA_MODEL.md).");
            }
            for (float f : v) {
                if (Float.isNaN(f) || Float.isInfinite(f)) {
                    throw new EmbeddingProviderException(false, "Embedding provider returned a non-finite value.");
                }
            }
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmbeddingProviderException(false, "Interrupted while waiting to retry embedding.");
        }
    }
}
