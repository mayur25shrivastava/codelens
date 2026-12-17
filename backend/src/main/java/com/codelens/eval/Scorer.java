package com.codelens.eval;

import com.codelens.eval.Question.ExpectedFile;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Retrieval scoring for one question against the ranked chunks a configuration returned (best first).
 * File level: hit@k, recall@k, reciprocal rank. Range level (only for expected files that give lines): does a
 * top-k chunk overlap the expected lines. Negative questions have nothing to retrieve and are never scored here.
 */
public final class Scorer {

    private Scorer() {}

    public static String normalizePath(String p) {
        String s = p.strip().replace('\\', '/');
        while (s.startsWith("./")) {
            s = s.substring(2);
        }
        return s;
    }

    private static Set<String> expectedPaths(Question q) {
        Set<String> s = new HashSet<>();
        for (ExpectedFile f : q.expectedFiles()) {
            s.add(normalizePath(f.path()));
        }
        return s;
    }

    /** 1-based rank of the first retrieved chunk from an expected file, or 0 when none is. */
    public static int firstRelevantRank(Question q, List<Retrieved> retrieved) {
        Set<String> expected = expectedPaths(q);
        for (int i = 0; i < retrieved.size(); i++) {
            if (expected.contains(normalizePath(retrieved.get(i).path()))) {
                return i + 1;
            }
        }
        return 0;
    }

    public static boolean hit(Question q, List<Retrieved> retrieved, int k) {
        int rank = firstRelevantRank(q, retrieved);
        return rank > 0 && rank <= k;
    }

    /** Share of the distinct expected files that appear in the top k. */
    public static double recall(Question q, List<Retrieved> retrieved, int k) {
        Set<String> expected = expectedPaths(q);
        if (expected.isEmpty()) {
            return 0.0;
        }
        Set<String> found = new HashSet<>();
        for (int i = 0; i < Math.min(k, retrieved.size()); i++) {
            String p = normalizePath(retrieved.get(i).path());
            if (expected.contains(p)) {
                found.add(p);
            }
        }
        return (double) found.size() / expected.size();
    }

    public static double reciprocalRank(Question q, List<Retrieved> retrieved) {
        int rank = firstRelevantRank(q, retrieved);
        return rank == 0 ? 0.0 : 1.0 / rank;
    }

    public static boolean hasRange(Question q) {
        return q.expectedFiles().stream().anyMatch(ExpectedFile::hasRange);
    }

    /** True if a top-k chunk overlaps any expected line range of the same file; only meaningful when hasRange(q). */
    public static boolean rangeOverlap(Question q, List<Retrieved> retrieved, int k) {
        for (int i = 0; i < Math.min(k, retrieved.size()); i++) {
            Retrieved r = retrieved.get(i);
            for (ExpectedFile f : q.expectedFiles()) {
                if (f.hasRange() && normalizePath(f.path()).equals(normalizePath(r.path()))
                        && r.startLine() <= f.endLine() && f.startLine() <= r.endLine()) {
                    return true;
                }
            }
        }
        return false;
    }
}
