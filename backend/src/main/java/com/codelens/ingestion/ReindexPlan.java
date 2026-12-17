package com.codelens.ingestion;

import java.util.List;

/** What a run has to do. toIndex = new or changed files; toDelete = paths no longer in the repo. */
public record ReindexPlan(List<ScannedFile> toIndex, List<String> toDelete, int unchanged, boolean incremental) {}
