package com.codelens.ingestion;

/** Maps a stage and file counts to a 0-100 percentage. Embedding dominates the time, so it gets most of the range. */
public final class ProgressMapper {

    private ProgressMapper() {}

    public static int pct(Stage stage, int done, int total) {
        return switch (stage) {
            case CLONING -> 2;
            case SCANNING -> 10;
            case EMBEDDING -> {
                if (total <= 0) {
                    yield 10;
                }
                int clamped = Math.max(0, Math.min(done, total));
                yield 10 + (int) (85L * clamped / total);
            }
            case FINALIZING -> 97;
        };
    }
}
