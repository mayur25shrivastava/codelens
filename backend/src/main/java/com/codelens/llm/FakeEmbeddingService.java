package com.codelens.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic hash-based vectors for tests and for running the stack without a model.
 * These carry NO semantic meaning: similar text does not produce similar vectors. Never use for real Q&A.
 */
public final class FakeEmbeddingService implements EmbeddingService {

    private final int dimensions;

    public FakeEmbeddingService(int dimensions) {
        this.dimensions = dimensions;
    }

    @Override
    public String modelName() {
        return "fake-hash-" + dimensions;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        List<float[]> out = new ArrayList<>(texts.size());
        for (String t : texts) {
            out.add(vectorFor(t));
        }
        return out;
    }

    private float[] vectorFor(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            float[] v = new float[dimensions];
            byte[] block = md.digest(text.getBytes(StandardCharsets.UTF_8));
            int pos = 0;
            int counter = 0;
            double norm = 0;
            for (int i = 0; i < dimensions; i++) {
                if (pos >= block.length) {
                    md.update(block);
                    md.update((byte) ++counter);
                    block = md.digest();
                    pos = 0;
                }
                v[i] = (block[pos++] & 0xFF) / 127.5f - 1f; // [-1, 1]
                norm += v[i] * v[i];
            }
            float inv = norm == 0 ? 1f : (float) (1.0 / Math.sqrt(norm));
            for (int i = 0; i < dimensions; i++) {
                v[i] *= inv;
            }
            return v;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
