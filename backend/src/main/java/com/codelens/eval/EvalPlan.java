package com.codelens.eval;

import java.util.List;

/** Cost control: how many LLM calls a run will make, worked out before any are made. */
public final class EvalPlan {

    private EvalPlan() {}

    /**
     * Calls to the chat model: query rewriting (follow-up questions only), reranking (every question), and, when
     * answers are evaluated, one answer per question plus the earlier user turns of a follow-up. Retrieval-time calls are counted twice
     * when answers are evaluated (retrieval is measured directly and again inside the answer). Rewrite calls for replayed
     * history turns are not counted, so with answers the figure is a slight under-estimate. Configs whose steps
     * can vary between runs are repeated {@code repeats} times.
     */
    public static long estimateLlmCalls(List<EvalConfig> configs, List<Question> questions, boolean answers, int repeats) {
        long total = 0;
        for (EvalConfig c : configs) {
            long perRun = 0;
            for (Question q : questions) {
                // Retrieval is measured directly, and again inside the answer call when answers are evaluated.
                int passes = answers ? 2 : 1;
                if (c.rewrite() && !q.history().isEmpty()) {
                    perRun += passes;
                }
                if (c.rerank()) {
                    perRun += (q.negative() ? 0 : 1) + (answers ? 1 : 0);
                }
                if (answers) {
                    perRun += 1 + q.history().stream().filter(t -> t.role().equals("user")).count();
                }
            }
            total += perRun * (c.nondeterministic() ? Math.max(1, repeats) : 1);
        }
        return total;
    }
}
