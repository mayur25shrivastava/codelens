package com.codelens.eval;

import com.codelens.eval.Aggregator.AnswerMetrics;
import com.codelens.eval.Aggregator.RetrievalMetrics;
import com.codelens.eval.RunResult.ConfigRun;
import com.codelens.eval.RunResult.QuestionRun;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * Renders results.json into a Markdown report. The renderer never invents or smooths anything: every number is computed
 * from the measured runs, unverified questions are kept out of the headline tables, and the limitations text is fixed.
 */
public final class ReportRenderer {

    private ReportRenderer() {}

    public static String render(RunResult r) {
        List<Question> verified = r.questions().stream().filter(Question::verified).toList();
        List<Question> unverified = r.questions().stream().filter(q -> !q.verified()).toList();
        StringBuilder md = new StringBuilder();
        md.append("# CodeLens evaluation report\n\n");
        setup(md, r, verified, unverified);
        md.append("## How to read this\n\n");
        int nPos = (int) verified.stream().filter(q -> !q.negative()).count();
        md.append("- Only **verified** questions are in the headline tables. Unverified ones are reported separately below.\n");
        if (nPos > 0) {
            md.append(String.format(Locale.ROOT, "- With %d verified retrieval questions, **one question moves a hit rate by %.1f points**. "
                    + "Differences of a few points between configurations are within what a single question can change and are not evidence of improvement. "
                    + "No significance test was run.\n", nPos, 100.0 / nPos));
        }
        md.append("- Retrieval metrics are about **files** (and line ranges where the question gives them), computed on the chunks that would be put into the model's context.\n");
        md.append("- Configurations that call an LLM while retrieving (rewrite, rerank) are repeated; their cells show the mean and the min to max range across runs.\n\n");

        md.append("## Headline: retrieval (verified questions)\n\n");
        if (verified.isEmpty()) {
            md.append("**No verified questions were run, so there are no headline numbers.** Verify questions in the question file "
                    + "(set `verified: true` after checking each against the pinned commit) and run again.\n\n");
        } else {
            summaryTable(md, r, verified);
            categoryTables(md, r, verified);
            if (r.meta().answersEvaluated()) {
                answerTable(md, r, verified);
            }
            failures(md, r, verified);
        }
        if (!unverified.isEmpty() && r.meta().includeUnverified()) {
            md.append("## NOT headline: unverified questions\n\n");
            md.append("These questions have not been checked by a human. Treat the numbers as a smoke test of the harness, not as a result.\n\n");
            summaryTable(md, r, unverified);
            if (r.meta().answersEvaluated()) {
                answerTable(md, r, unverified);
            }
        }
        indexTable(md, r);
        md.append("## Limitations\n\n");
        md.append("- The question set is small and written by the project author; results depend heavily on its quality. The target repository is small, so retrieval is easier than on a large codebase.\n");
        md.append("- Answer-point coverage is a **lexical** check (the expected phrase must appear verbatim); it does not judge meaning. No LLM judge was used.\n");
        md.append("- LLM steps are not deterministic even at temperature 0; repeats show the spread but do not remove it.\n");
        md.append("- Latency is wall-clock on one machine, including network calls to the embedding and chat providers, and is not comparable across setups.\n");
        md.append("- Token cost is recorded only for answers (not for rewrite, rerank or embedding calls).\n");
        return md.toString();
    }

    // ---- sections -------------------------------------------------------------------------------------------

    private static void setup(StringBuilder md, RunResult r, List<Question> verified, List<Question> unverified) {
        RunResult.Meta m = r.meta();
        md.append("## Setup\n\n| | |\n|---|---|\n");
        row(md, "Label", m.label());
        row(md, "Repository", m.repoUrl());
        row(md, "Commit", "`" + m.commitSha() + "`");
        row(md, "Run started (UTC)", m.startedAt());
        row(md, "Embedding", m.embeddingProvider() + " / " + m.embeddingModel() + " (" + m.embeddingDimensions() + " dims)");
        row(md, "Chat model", m.answersEvaluated() || r.configs().stream().anyMatch(c -> c.config().rerank() || c.config().rewrite())
                ? m.llmProvider() + " / " + m.llmModel() : "not used in this run");
        row(md, "Questions", verified.size() + " verified, " + unverified.size() + " unverified"
                + (m.includeUnverified() ? " (unverified included, reported separately)" : " (unverified not run)"));
        row(md, "Repeats for LLM-dependent configs", String.valueOf(m.repeats()));
        row(md, "Answers evaluated", m.answersEvaluated() ? "yes" : "no (retrieval only)");
        row(md, "Tool version", m.toolVersion());
        md.append('\n');
    }

    private static void summaryTable(StringBuilder md, RunResult r, List<Question> qs) {
        EvalConfig base = r.configs().isEmpty() ? null : r.configs().get(0).config();
        md.append("| Config | Chunker | Header | Search | Rerank | Rewrite | Merge | k | hit@1 | hit@3 | hit@5 | hit@k | recall@k | MRR | range overlap@k | Δ hit@k vs ").append(base == null ? "-" : base.name())
                .append(" | retrieval p50 ms | p95 ms |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        Set<String> ids = qs.stream().map(Question::id).collect(Collectors.toSet());
        double baseHit = Double.NaN;
        for (int i = 0; i < r.configs().size(); i++) {
            ConfigRun cr = r.configs().get(i);
            EvalConfig c = cr.config();
            List<RetrievalMetrics> per = perRepeat(cr, qs);
            Stats.Spread hitK = Stats.Spread.of(per.stream().map(x -> x.hitAt().get(c.k())).toList());
            Stats.Spread mrr = Stats.Spread.of(per.stream().map(RetrievalMetrics::mrr).toList());
            if (i == 0) {
                baseHit = hitK.mean();
            }
            List<Long> lat = Aggregator.retrievalMillis(cr.repeats(), ids);
            md.append("| ").append(c.name()).append(" | ").append(c.chunker()).append(" | ").append(c.header() ? "on" : "off")
                    .append(" | ").append(c.search()).append(" | ").append(c.rerank() ? "on" : "off").append(" | ")
                    .append(c.rewrite() ? "on" : "off").append(" | ").append(c.merge() ? "on" : "off").append(" | ").append(c.k())
                    .append(" | ").append(atK(per, 1, c)).append(" | ").append(atK(per, 3, c)).append(" | ").append(atK(per, 5, c))
                    .append(" | ").append(spread(hitK)).append(" | ")
                    .append(pct(mean(per, x -> x.recallAt().get(c.k())))).append(" | ").append(spread(mrr)).append(" | ")
                    .append(overlapCell(per)).append(" | ").append(i == 0 ? "baseline" : delta(hitK.mean(), baseHit))
                    .append(" | ").append(ms(Stats.percentile(lat, 50))).append(" | ").append(ms(Stats.percentile(lat, 95))).append(" |\n");
        }
        md.append('\n');
        int errors = r.configs().stream().mapToInt(cr -> perRepeat(cr, qs).stream().mapToInt(RetrievalMetrics::errors).sum()).sum();
        if (errors > 0) {
            md.append("**").append(errors).append(" question run(s) failed and are counted as misses.** See results.json for the error text.\n\n");
        }
    }

    private static void categoryTables(StringBuilder md, RunResult r, List<Question> qs) {
        TreeSet<Category> cats = new TreeSet<>();
        qs.stream().filter(q -> !q.negative()).forEach(q -> cats.add(q.category()));
        if (cats.isEmpty()) {
            return;
        }
        md.append("### By category: hit@k (final k of each config)\n\n| Category | n |");
        r.configs().forEach(c -> md.append(' ').append(c.config().name()).append(" |"));
        md.append("\n|---|---|").append("---|".repeat(r.configs().size())).append('\n');
        for (Category cat : cats) {
            List<Question> sub = qs.stream().filter(q -> q.category() == cat).toList();
            md.append("| ").append(cat.label()).append(" | ").append(sub.size()).append(" |");
            for (ConfigRun cr : r.configs()) {
                md.append(' ').append(pct(mean(perRepeat(cr, sub), x -> x.hitAt().get(cr.config().k())))).append(" |");
            }
            md.append('\n');
        }
        md.append("\nCategories with few questions are noisy: read the `n` column before comparing rows.\n\n");
    }

    private static void answerTable(StringBuilder md, RunResult r, List<Question> qs) {
        md.append("### Answers\n\n");
        md.append("| Config | Correct refusals (negatives) | False refusals (positives) | Citation hits | Answer-point coverage (lexical) | answer p50 ms | p95 ms | tokens in | tokens out | cost USD | failed |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (ConfigRun cr : r.configs()) {
            List<AnswerMetrics> per = new ArrayList<>();
            for (List<QuestionRun> rep : cr.repeats()) {
                per.add(Aggregator.answers(qs, byId(rep)));
            }
            AnswerMetrics a = per.get(0);
            if (a.nPositive() + a.nNegative() == 0) {
                continue;
            }
            md.append("| ").append(cr.config().name()).append(" | ").append(rate(a.correctRefusalRate(), a.nNegative()))
                    .append(" | ").append(rate(a.falseRefusalRate(), a.nPositive())).append(" | ")
                    .append(rate(a.citationHitRate(), a.nCitationEligible())).append(" | ")
                    .append(rate(a.pointCoverage(), a.nPointQuestions())).append(" | ").append(ms(a.p50Millis())).append(" | ")
                    .append(ms(a.p95Millis())).append(" | ").append(a.inputTokens()).append(" | ").append(a.outputTokens())
                    .append(" | ").append(String.format(Locale.ROOT, "%.4f", a.costUsd())).append(" | ").append(a.errors()).append(" |\n");
        }
        md.append("\nFirst repeat shown. Citation hits: among answered positive questions, the share citing at least one expected file. "
                + "Refusal rates use the number of negative / positive questions in the column's parentheses.\n\n");
    }

    private static void failures(StringBuilder md, RunResult r, List<Question> qs) {
        md.append("## Misses (first repeat, hit@k = 0)\n\n");
        boolean any = false;
        for (ConfigRun cr : r.configs()) {
            Map<String, QuestionRun> runs = byId(cr.repeats().get(0));
            List<String> misses = new ArrayList<>();
            for (Question q : qs) {
                if (q.negative()) {
                    continue;
                }
                QuestionRun run = runs.get(q.id());
                List<Retrieved> got = run == null ? List.of() : run.retrieved();
                if (!Scorer.hit(q, got, cr.config().k())) {
                    misses.add("`" + q.id() + "` (" + q.category().label() + "): " + clip(q.text(), 90)
                            + (run != null && run.error() != null ? " **[run failed]**" : ""));
                }
            }
            if (!misses.isEmpty()) {
                any = true;
                md.append("**").append(cr.config().name()).append("** (").append(misses.size()).append(")\n\n");
                misses.forEach(m -> md.append("- ").append(m).append('\n'));
                md.append('\n');
            }
        }
        if (!any) {
            md.append("No misses.\n\n");
        } else {
            md.append("Why each one missed (chunk boundary, vocabulary, multi-file) is a manual analysis and is not generated here.\n\n");
        }
    }

    private static void indexTable(StringBuilder md, RunResult r) {
        Map<String, RunResult.IndexInfo> seen = new LinkedHashMap<>();
        r.configs().forEach(c -> seen.putIfAbsent(c.index().profileKey(), c.index()));
        md.append("## Indexes\n\n| Profile | Reused | Files | Chunks | Index time (s) | Chunker version |\n|---|---|---|---|---|---|\n");
        seen.values().forEach(i -> md.append("| ").append(i.profileKey()).append(" | ").append(i.reused() ? "yes" : "no")
                .append(" | ").append(i.fileCount()).append(" | ").append(i.chunkCount()).append(" | ")
                .append(i.reused() ? "-" : String.valueOf(i.indexSeconds())).append(" | ").append(i.chunkerVersion()).append(" |\n"));
        md.append('\n');
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private static List<RetrievalMetrics> perRepeat(ConfigRun cr, List<Question> qs) {
        List<Integer> ks = new ArrayList<>(new TreeSet<>(List.of(1, 3, 5, cr.config().k())));
        ks.removeIf(k -> k > cr.config().k());
        List<RetrievalMetrics> out = new ArrayList<>();
        for (List<QuestionRun> rep : cr.repeats()) {
            out.add(Aggregator.retrieval(qs, byId(rep), cr.config().k(), ks));
        }
        return out;
    }

    private static Map<String, QuestionRun> byId(List<QuestionRun> runs) {
        Map<String, QuestionRun> m = new LinkedHashMap<>();
        runs.forEach(x -> m.put(x.questionId(), x));
        return m;
    }

    private static double mean(List<RetrievalMetrics> per, ToDoubleFunction<RetrievalMetrics> f) {
        return Stats.mean(per.stream().map(x -> f.applyAsDouble(x)).toList());
    }

    private static String atK(List<RetrievalMetrics> per, int k, EvalConfig c) {
        if (k > c.k() || !per.get(0).hitAt().containsKey(k)) {
            return "-";
        }
        return pct(mean(per, x -> x.hitAt().get(k)));
    }

    private static String overlapCell(List<RetrievalMetrics> per) {
        RetrievalMetrics first = per.get(0);
        return first.nRange() == 0 ? "-" : pct(mean(per, RetrievalMetrics::rangeOverlapAtFinal)) + " (n=" + first.nRange() + ")";
    }

    private static String spread(Stats.Spread s) {
        if (Double.isNaN(s.mean())) {
            return "-";
        }
        return s.runs() > 1 ? pct(s.mean()) + " (" + pct(s.min()) + " to " + pct(s.max()) + ", " + s.runs() + " runs)" : pct(s.mean());
    }

    private static String delta(double v, double base) {
        return Double.isNaN(v) || Double.isNaN(base) ? "-" : String.format(Locale.ROOT, "%+.1f pts", (v - base) * 100);
    }

    static String pct(double v) {
        return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.1f%%", v * 100);
    }

    private static String rate(double v, int n) {
        return Double.isNaN(v) ? "-" : pct(v) + " (n=" + n + ")";
    }

    private static String ms(double v) {
        return Double.isNaN(v) ? "-" : String.valueOf(Math.round(v));
    }

    private static String clip(String s, int max) {
        String one = s.replace('\n', ' ').replace("|", "\\|");
        return one.length() <= max ? one : one.substring(0, max - 1) + "…";
    }

    private static void row(StringBuilder md, String k, String v) {
        md.append("| ").append(k).append(" | ").append(v == null ? "-" : v.replace("|", "\\|")).append(" |\n");
    }
}
