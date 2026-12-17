package com.codelens.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RrfTest {

    private static RetrievedChunk c(String name, double sim) {
        return new RetrievedChunk(UUID.nameUUIDFromBytes(name.getBytes()), "f", 1, 2, name, "x", sim);
    }

    private final List<RetrievedChunk> vector = List.of(c("A", 0.9), c("B", 0.8), c("C", 0.7));
    private final List<RetrievedChunk> keyword = List.of(c("C", 0), c("D", 0), c("A", 0));

    private static List<String> names(List<RetrievedChunk> l) {
        return l.stream().map(RetrievedChunk::symbolName).toList();
    }

    @Test
    void chunksFoundByBothListsRankFirstAndKeywordOnlyHitsAreIncluded() {
        var fused = Rrf.fuse(List.of(vector, keyword), new double[] {1, 1}, 60, 10);
        assertThat(names(fused)).containsExactly("A", "C", "B", "D");
        assertThat(fused.get(1).similarity()).isEqualTo(0.7); // keeps the vector similarity
    }

    @Test
    void respectsLimitWeightsAndEmptyInput() {
        assertThat(Rrf.fuse(List.of(vector, keyword), new double[] {1, 1}, 60, 2)).hasSize(2);
        assertThat(names(Rrf.fuse(List.of(vector, keyword), new double[] {1, 5}, 60, 10)).get(0)).isEqualTo("C");
        assertThat(Rrf.fuse(List.of(List.of(), List.of()), null, 60, 5)).isEmpty();
    }
}
