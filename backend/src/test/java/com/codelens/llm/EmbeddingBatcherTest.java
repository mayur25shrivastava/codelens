package com.codelens.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EmbeddingBatcherTest {

    /** Fails the first {@code failures} calls with a retryable error, then delegates. */
    static class Flaky implements EmbeddingService {
        final FakeEmbeddingService delegate = new FakeEmbeddingService(8);
        final List<Integer> batchSizes = new ArrayList<>();
        int failures;
        boolean retryable = true;
        boolean wrongDimension;

        @Override public String modelName() { return "flaky"; }
        @Override public int dimensions() { return 8; }

        @Override
        public List<float[]> embed(List<String> texts) {
            if (failures-- > 0) {
                throw new EmbeddingProviderException(retryable, "boom");
            }
            batchSizes.add(texts.size());
            return wrongDimension ? List.of(new float[3]) : delegate.embed(texts);
        }
    }

    private static List<String> texts(int n) {
        List<String> t = new ArrayList<>();
        for (int i = 0; i < n; i++) t.add("text-" + i);
        return t;
    }

    @Test
    void splitsIntoBatchesAndKeepsOrder() {
        Flaky s = new Flaky();
        List<float[]> out = new EmbeddingBatcher(s, 4, 2, ms -> {}).embedAll(texts(10));
        assertThat(s.batchSizes).containsExactly(4, 4, 2);
        assertThat(out).hasSize(10);
        assertThat(out.get(7)).isEqualTo(s.delegate.embed(List.of("text-7")).get(0));
    }

    @Test
    void retriesTransientFailuresWithBackoff() {
        Flaky s = new Flaky();
        s.failures = 2;
        List<Long> sleeps = new ArrayList<>();
        new EmbeddingBatcher(s, 10, 3, sleeps::add).embedAll(texts(3));
        assertThat(sleeps).containsExactly(500L, 1000L);
    }

    @Test
    void givesUpAfterMaxRetriesAndDoesNotRetryPermanentErrors() {
        Flaky transientFail = new Flaky();
        transientFail.failures = 10;
        assertThatThrownBy(() -> new EmbeddingBatcher(transientFail, 10, 2, ms -> {}).embedAll(texts(1)))
                .isInstanceOf(EmbeddingProviderException.class);

        Flaky permanent = new Flaky();
        permanent.failures = 1;
        permanent.retryable = false;
        List<Long> sleeps = new ArrayList<>();
        assertThatThrownBy(() -> new EmbeddingBatcher(permanent, 10, 5, sleeps::add).embedAll(texts(1)))
                .isInstanceOf(EmbeddingProviderException.class);
        assertThat(sleeps).isEmpty();
    }

    @Test
    void rejectsWrongDimensionOrCount() {
        Flaky s = new Flaky();
        s.wrongDimension = true;
        assertThatThrownBy(() -> new EmbeddingBatcher(s, 10, 0, ms -> {}).embedAll(texts(1)))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("dimension");
    }

    @Test
    void fakeEmbeddingsAreDeterministicAndNormalized() {
        FakeEmbeddingService f = new FakeEmbeddingService(768);
        float[] a = f.embed(List.of("hello")).get(0);
        assertThat(a).hasSize(768).isEqualTo(f.embed(List.of("hello")).get(0));
        assertThat(a).isNotEqualTo(f.embed(List.of("world")).get(0));
        double norm = 0;
        for (float x : a) norm += x * x;
        assertThat(norm).isBetween(0.999, 1.001);
    }
}
