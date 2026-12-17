package com.codelens.ingestion;

/** Receives pipeline progress. Implementations must not throw. */
public interface ProgressListener {

    ProgressListener NONE = new ProgressListener() {
        @Override public void stage(Stage stage) {}
        @Override public void files(int done, int total) {}
    };

    void stage(Stage stage);

    /** Files indexed so far out of the files that need indexing in this run (EMBEDDING stage). */
    void files(int done, int total);
}
