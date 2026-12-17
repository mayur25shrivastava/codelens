package com.codelens.eval;

import java.util.List;

/**
 * Everything one eval run produced, as plain data. It is written to results.json and the report can be rendered from
 * that file alone, later and without a database. Nothing in here is an estimate: each value was measured in the run.
 */
public record RunResult(Meta meta, List<Question> questions, List<ConfigRun> configs) {

    public record Meta(
            String label,
            String repoUrl,
            String commitSha,
            String startedAt,
            String embeddingProvider,
            String embeddingModel,
            int embeddingDimensions,
            String llmProvider,
            String llmModel,
            boolean answersEvaluated,
            boolean includeUnverified,
            int repeats,
            String toolVersion) {}

    /** How the index for a profile was built (or that an existing one was reused). */
    public record IndexInfo(String profileKey, boolean reused, int fileCount, int chunkCount, long indexSeconds,
                            String chunkerVersion) {}

    public record ConfigRun(EvalConfig config, IndexInfo index, List<List<QuestionRun>> repeats) {}

    public record QuestionRun(String questionId, List<Retrieved> retrieved, long retrievalMillis, AnswerRun answer,
                              String error) {}

    public record AnswerRun(boolean grounded, String text, List<String> citedPaths, int inputTokens, int outputTokens,
                            double costUsd, long millis) {}
}
