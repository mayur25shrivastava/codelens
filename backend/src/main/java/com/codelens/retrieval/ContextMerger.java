package com.codelens.retrieval;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Joins chunks of the same file that overlap or touch into one continuous chunk, so the model reads a method and
 * its neighbours as one block instead of repeated fragments. Content is always exact contiguous source lines, so the
 * merged chunk's start/end lines stay truthful for citations. The merged chunk keeps the rank of its best member.
 */
public final class ContextMerger {

    private ContextMerger() {}

    public static List<RetrievedChunk> merge(List<RetrievedChunk> ranked, int maxMergedChars) {
        List<RetrievedChunk> out = new ArrayList<>();
        boolean[] used = new boolean[ranked.size()];
        for (int i = 0; i < ranked.size(); i++) {
            if (used[i]) {
                continue;
            }
            used[i] = true;
            RetrievedChunk acc = ranked.get(i);
            Set<String> symbols = new LinkedHashSet<>();
            addSymbol(symbols, acc.symbolName());
            boolean grew = true;
            while (grew) {
                grew = false;
                for (int j = i + 1; j < ranked.size(); j++) {
                    RetrievedChunk o = ranked.get(j);
                    if (used[j] || !o.path().equals(acc.path()) || !touches(acc, o)) {
                        continue;
                    }
                    RetrievedChunk joined = join(acc, o);
                    if (joined.content().length() > maxMergedChars) {
                        continue;
                    }
                    acc = joined;
                    addSymbol(symbols, o.symbolName());
                    used[j] = true;
                    grew = true;
                }
            }
            String symbol = symbols.isEmpty() ? null : String.join(", ", symbols.stream().limit(3).toList());
            out.add(new RetrievedChunk(acc.chunkId(), acc.path(), acc.startLine(), acc.endLine(), symbol,
                    acc.content(), acc.similarity()));
        }
        return List.copyOf(out);
    }

    private static void addSymbol(Set<String> symbols, String s) {
        if (s != null && !s.isBlank()) {
            symbols.add(s);
        }
    }

    private static boolean touches(RetrievedChunk a, RetrievedChunk b) {
        return b.startLine() <= a.endLine() + 1 && a.startLine() <= b.endLine() + 1;
    }

    private static RetrievedChunk join(RetrievedChunk a, RetrievedChunk b) {
        RetrievedChunk first = a.startLine() <= b.startLine() ? a : b;
        RetrievedChunk second = first == a ? b : a;
        int end = Math.max(first.endLine(), second.endLine());
        String content = first.content();
        if (second.endLine() > first.endLine()) {
            String[] lines = second.content().split("\n", -1);
            int skip = Math.max(0, first.endLine() + 1 - second.startLine()); // overlap already present in first
            if (skip < lines.length) {
                content = content + "\n" + String.join("\n", java.util.Arrays.copyOfRange(lines, skip, lines.length));
            }
        }
        return new RetrievedChunk(a.chunkId(), a.path(), first.startLine(), end, a.symbolName(), content,
                Math.max(a.similarity(), b.similarity()));
    }
}
