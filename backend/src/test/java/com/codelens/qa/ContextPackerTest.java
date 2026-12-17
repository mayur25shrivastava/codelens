package com.codelens.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.retrieval.RetrievedChunk;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ContextPackerTest {

    private static RetrievedChunk chunk(String path, int s, int e, String content) {
        return new RetrievedChunk(UUID.randomUUID(), path, s, e, null, content, 0.9);
    }

    @Test
    void dropsContainedChunksAndStopsAtBudget() {
        var ranked = List.of(chunk("f", 1, 100, "x".repeat(300)), chunk("f", 10, 20, "y".repeat(50)),
                chunk("g", 1, 5, "z".repeat(300)), chunk("h", 1, 5, "w".repeat(300)));
        var packed = ContextPacker.pack(ranked, 1100); // each 300-char chunk costs 500 with overhead
        assertThat(packed).extracting(RetrievedChunk::path).containsExactly("f", "g");
        assertThat(ContextPacker.pack(ranked, 400)).hasSize(1);
        assertThat(ContextPacker.pack(List.of(), 1000)).isEmpty();
    }

    @Test
    void truncatesAnOversizedFirstChunkByWholeLinesAndAdjustsEndLine() {
        String big = String.join("\n", Collections.nCopies(100, "0123456789"));
        var packed = ContextPacker.pack(List.of(chunk("f", 1, 100, big)), 600);
        assertThat(packed).hasSize(1);
        RetrievedChunk c = packed.get(0);
        assertThat(c.content()).endsWith("[truncated]").hasSizeLessThanOrEqualTo(600);
        int keptLines = c.content().replace("\n[truncated]", "").split("\n", -1).length;
        assertThat(c.endLine()).isEqualTo(keptLines).isLessThan(100);
    }
}
