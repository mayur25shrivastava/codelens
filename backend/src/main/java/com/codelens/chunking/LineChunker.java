package com.codelens.chunking;

import java.util.ArrayList;
import java.util.List;

/**
 * Fixed-window line chunker with overlap (docs/RAG_DESIGN.md section 2).
 *
 * <p>Windows prefer to end just after a blank line found in the last few lines of the window, so chunks
 * tend to break between logical blocks. A window is shrunk to respect {@code maxChars}; a single line
 * longer than that is split into pieces that share the same line number.
 */
public final class LineChunker implements Chunker {

    public static final String VERSION = "line-v1";
    private static final int BLANK_LOOKBACK = 10;

    private final int windowLines;
    private final int overlapLines;
    private final int maxChars;

    public LineChunker(int windowLines, int overlapLines, int maxChars) {
        if (windowLines < 1) {
            throw new IllegalArgumentException("windowLines must be >= 1");
        }
        if (overlapLines < 0 || overlapLines >= windowLines) {
            throw new IllegalArgumentException("overlapLines must be in [0, windowLines)");
        }
        if (maxChars < 1) {
            throw new IllegalArgumentException("maxChars must be >= 1");
        }
        this.windowLines = windowLines;
        this.overlapLines = overlapLines;
        this.maxChars = maxChars;
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public List<CodeChunk> chunk(String path, String language, String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        String[] lines = content.split("\r?\n", -1);
        int n = lines.length;
        if (n > 0 && lines[n - 1].isEmpty()) {
            n--; // trailing newline does not create an extra line
        }

        List<CodeChunk> out = new ArrayList<>();
        int start = 0;
        while (start < n) {
            int end = Math.min(start + windowLines, n);
            if (end < n) {
                end = preferBlankBreak(lines, start, end);
            }
            end = fitToMaxChars(lines, start, end);

            if (end == start) {
                // The first line alone exceeds maxChars: emit it in pieces and move on without overlap.
                emitLongLine(out, lines[start], start + 1);
                start = start + 1;
                continue;
            }

            addIfNotBlank(out, lines, start, end);
            if (end >= n) {
                break;
            }
            start = Math.max(end - overlapLines, start + 1);
        }
        return out;
    }

    private static int preferBlankBreak(String[] lines, int start, int end) {
        int floor = Math.max(start + 1, end - BLANK_LOOKBACK);
        for (int i = end - 1; i >= floor; i--) {
            if (lines[i].isBlank()) {
                return i + 1;
            }
        }
        return end;
    }

    /** Largest end in (start, end] whose joined text fits in maxChars; returns start if even one line does not fit. */
    private int fitToMaxChars(String[] lines, int start, int end) {
        long total = 0;
        int fit = start;
        for (int i = start; i < end; i++) {
            total += lines[i].length() + 1L;
            if (total > maxChars) {
                break;
            }
            fit = i + 1;
        }
        return fit;
    }

    private void emitLongLine(List<CodeChunk> out, String line, int lineNo) {
        if (line.isBlank()) {
            return;
        }
        for (int off = 0; off < line.length(); off += maxChars) {
            String piece = line.substring(off, Math.min(line.length(), off + maxChars));
            out.add(new CodeChunk(lineNo, lineNo, piece, null, "window"));
        }
    }

    private static void addIfNotBlank(List<CodeChunk> out, String[] lines, int start, int end) {
        StringBuilder sb = new StringBuilder();
        boolean anyText = false;
        for (int i = start; i < end; i++) {
            if (i > start) {
                sb.append('\n');
            }
            sb.append(lines[i]);
            if (!lines[i].isBlank()) {
                anyText = true;
            }
        }
        if (anyText) {
            out.add(new CodeChunk(start + 1, end, sb.toString(), null, "window"));
        }
    }
}
