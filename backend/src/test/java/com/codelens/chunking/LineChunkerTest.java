package com.codelens.chunking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class LineChunkerTest {

    private static String lines(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= n; i++) {
            sb.append("line").append(i).append('\n');
        }
        return sb.toString();
    }

    private final LineChunker chunker = new LineChunker(60, 10, 2000);

    @Test
    void blankInputGivesNoChunks() {
        assertThat(chunker.chunk("a", "text", "")).isEmpty();
        assertThat(chunker.chunk("a", "text", "  \n \n")).isEmpty();
    }

    @Test
    void smallFileIsOneChunkWithExactLines() {
        List<CodeChunk> r = chunker.chunk("a", "text", "x\ny\nz\n");
        assertThat(r).hasSize(1);
        assertThat(r.get(0).startLine()).isEqualTo(1);
        assertThat(r.get(0).endLine()).isEqualTo(3);
        assertThat(r.get(0).content()).isEqualTo("x\ny\nz");
    }

    @Test
    void windowsOverlapAndCoverEveryLine() {
        List<CodeChunk> r = chunker.chunk("a", "text", lines(150));
        assertThat(r.get(0).startLine()).isEqualTo(1);
        assertThat(r.get(0).endLine()).isEqualTo(60);
        assertThat(r.get(1).startLine()).isEqualTo(51);
        assertThat(r.get(r.size() - 1).endLine()).isEqualTo(150);
        boolean[] covered = new boolean[151];
        int prevStart = 0;
        for (CodeChunk c : r) {
            assertThat(c.startLine()).isGreaterThan(prevStart);
            prevStart = c.startLine();
            for (int i = c.startLine(); i <= c.endLine(); i++) {
                covered[i] = true;
            }
        }
        for (int i = 1; i <= 150; i++) {
            assertThat(covered[i]).as("line %d covered", i).isTrue();
        }
    }

    @Test
    void prefersBreakingAfterABlankLine() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 100; i++) {
            sb.append(i == 55 ? "" : "l" + i).append('\n');
        }
        assertThat(chunker.chunk("a", "text", sb.toString()).get(0).endLine()).isEqualTo(55);
    }

    @Test
    void respectsMaxCharsAndSplitsVeryLongLines() {
        for (CodeChunk c : new LineChunker(60, 5, 50).chunk("a", "text", lines(200))) {
            assertThat(c.content().length()).isLessThanOrEqualTo(50);
        }
        List<CodeChunk> r = new LineChunker(10, 2, 100).chunk("a", "js", "x".repeat(250) + "\nshort\n");
        assertThat(r).hasSize(4);
        assertThat(r.get(0).startLine()).isEqualTo(1);
        assertThat(r.get(2).endLine()).isEqualTo(1);
        assertThat(r.get(3).content()).isEqualTo("short");
    }

    @Test
    void handlesCrlfAndZeroOverlapAndRejectsBadArguments() {
        assertThat(chunker.chunk("a", "text", "a\r\nb\r\n").get(0).content()).isEqualTo("a\nb");
        List<CodeChunk> z = new LineChunker(10, 0, 5000).chunk("a", "text", lines(25));
        assertThat(z).hasSize(3);
        assertThat(z.get(1).startLine()).isEqualTo(11);
        assertThatThrownBy(() -> new LineChunker(10, 10, 100)).isInstanceOf(IllegalArgumentException.class);
    }
}
