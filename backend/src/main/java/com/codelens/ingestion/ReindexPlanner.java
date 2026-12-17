package com.codelens.ingestion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Decides, per file, what to embed again. The file content hash is the change signal. */
public final class ReindexPlanner {

    private ReindexPlanner() {}

    /**
     * @param existing path -> content hash of what is already indexed (ignored when not incremental)
     * @param incremental false means everything is indexed from scratch (the caller clears old data first)
     */
    public static ReindexPlan plan(Map<String, String> existing, List<ScannedFile> scanned, boolean incremental) {
        if (!incremental) {
            return new ReindexPlan(List.copyOf(scanned), List.of(), 0, false);
        }
        List<ScannedFile> toIndex = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int unchanged = 0;
        for (ScannedFile f : scanned) {
            seen.add(f.path());
            String old = existing.get(f.path());
            if (old != null && old.equals(f.contentHash())) {
                unchanged++;
            } else {
                toIndex.add(f);
            }
        }
        List<String> toDelete = new ArrayList<>();
        for (String path : existing.keySet()) {
            if (!seen.contains(path)) {
                toDelete.add(path);
            }
        }
        toDelete.sort(String::compareTo);
        return new ReindexPlan(List.copyOf(toIndex), List.copyOf(toDelete), unchanged, true);
    }
}
