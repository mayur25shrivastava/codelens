package com.codelens.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ContextMergerTest {

    private static String lines(int a, int b) {
        return IntStream.rangeClosed(a, b).mapToObj(i -> "L" + i).collect(Collectors.joining("\n"));
    }

    private static RetrievedChunk c(String name, String path, int s, int e) {
        return new RetrievedChunk(UUID.nameUUIDFromBytes(name.getBytes()), path, s, e, name, lines(s, e), 0.5);
    }

    @Test
    void overlappingAndTouchingChunksOfOneFileBecomeOneExactBlock() {
        var out = ContextMerger.merge(List.of(c("A", "f", 1, 10), c("B", "f", 8, 20), c("C", "g", 1, 3),
                c("D", "f", 21, 25), c("E", "f", 40, 45)), 6000);
        assertThat(out).hasSize(3);
        assertThat(out.get(0).startLine()).isEqualTo(1);
        assertThat(out.get(0).endLine()).isEqualTo(25);
        assertThat(out.get(0).content()).isEqualTo(lines(1, 25));
        assertThat(out.get(0).symbolName()).isEqualTo("A, B, D");
        assertThat(out.get(1).path()).isEqualTo("g");
        assertThat(out.get(2).startLine()).isEqualTo(40);
    }

    @Test
    void containedChunksReversedOrderAndSizeCap() {
        assertThat(ContextMerger.merge(List.of(c("A", "f", 1, 20), c("B", "f", 5, 8)), 6000))
                .singleElement().satisfies(m -> assertThat(m.content()).isEqualTo(lines(1, 20)));
        assertThat(ContextMerger.merge(List.of(c("B", "f", 11, 20), c("A", "f", 1, 10)), 6000))
                .singleElement().satisfies(m -> {
                    assertThat(m.startLine()).isEqualTo(1);
                    assertThat(m.content()).isEqualTo(lines(1, 20));
                });
        assertThat(ContextMerger.merge(List.of(c("A", "f", 1, 10), c("B", "f", 11, 20)), 30)).hasSize(2);
        assertThat(ContextMerger.merge(List.of(), 100)).isEmpty();
    }
}
