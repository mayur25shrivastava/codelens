package com.codelens.qa;

import com.codelens.retrieval.RetrievedChunk;
import java.util.ArrayList;
import java.util.List;

/**
 * Chooses which retrieved chunks go into the prompt, in rank order, within a character budget.
 * Drops chunks fully contained in an already chosen chunk of the same file. Merging of adjacent chunks happens
 * earlier, in {@code ContextMerger}; the budget is characters (about 3.5 per token), not a real tokenizer.
 */
public final class ContextPacker {

    private static final int PER_SOURCE_OVERHEAD = 200;
    private static final String TRUNCATED = "\n[truncated]";

    private ContextPacker() {}

    public static List<RetrievedChunk> pack(List<RetrievedChunk> ranked, int maxChars) {
        List<RetrievedChunk> chosen = new ArrayList<>();
        int used = 0;
        for (RetrievedChunk c : ranked) {
            if (containedInAny(c, chosen)) {
                continue;
            }
            int cost = c.content().length() + PER_SOURCE_OVERHEAD;
            if (used + cost > maxChars) {
                if (chosen.isEmpty()) {
                    chosen.add(truncate(c, Math.max(0, maxChars - PER_SOURCE_OVERHEAD - TRUNCATED.length())));
                }
                break;
            }
            chosen.add(c);
            used += cost;
        }
        return List.copyOf(chosen);
    }

    private static boolean containedInAny(RetrievedChunk c, List<RetrievedChunk> chosen) {
        for (RetrievedChunk o : chosen) {
            if (o.path().equals(c.path()) && o.startLine() <= c.startLine() && c.endLine() <= o.endLine()) {
                return true;
            }
        }
        return false;
    }

    /** Keeps whole lines only, so the cited end line stays truthful. */
    private static RetrievedChunk truncate(RetrievedChunk c, int maxContentChars) {
        String[] lines = c.content().split("\n", -1);
        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (String line : lines) {
            if (sb.length() + line.length() + 1 > maxContentChars) {
                break;
            }
            if (kept > 0) {
                sb.append('\n');
            }
            sb.append(line);
            kept++;
        }
        if (kept == 0) {
            kept = 1;
            sb.append(lines[0], 0, Math.min(lines[0].length(), Math.max(0, maxContentChars)));
        }
        return c.withContent(sb + TRUNCATED, c.startLine() + kept - 1);
    }
}
