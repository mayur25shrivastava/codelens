package com.codelens.eval;

import com.codelens.eval.RunResult.AnswerRun;
import com.codelens.eval.RunResult.QuestionRun;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Turns raw per-question runs into the numbers of the report. Pure functions over measured data. */
public final class Aggregator {

    private Aggregator() {}

    public record RetrievalMetrics(int n, int errors, Map<Integer, Double> hitAt, Map<Integer, Double> recallAt, double mrr,
                                   int nRange, double rangeOverlapAtFinal) {}

    public record AnswerMetrics(int nPositive, int nNegative, double correctRefusalRate, double falseRefusalRate,
                                int nCitationEligible, double citationHitRate, int nPointQuestions, double pointCoverage,
                                double p50Millis, double p95Millis, long inputTokens, long outputTokens, double costUsd,
                                int errors) {}

    /** Over the non-negative questions of the list; a question whose run failed counts as a miss and as an error. */
    public static RetrievalMetrics retrieval(List<Question> questions, Map<String, QuestionRun> runs, int finalK,
                                             List<Integer> ks) {
        List<Question> positives = questions.stream().filter(q -> !q.negative()).toList();
        Map<Integer, Double> hit = new LinkedHashMap<>();
        Map<Integer, Double> recall = new LinkedHashMap<>();
        int errors = 0;
        double rr = 0;
        int nRange = 0;
        double overlap = 0;
        Map<Integer, Double> hitSum = new LinkedHashMap<>();
        Map<Integer, Double> recallSum = new LinkedHashMap<>();
        for (int k : ks) {
            hitSum.put(k, 0.0);
            recallSum.put(k, 0.0);
        }
        for (Question q : positives) {
            QuestionRun run = runs.get(q.id());
            if (run == null || run.error() != null) {
                errors++;
            }
            List<Retrieved> got = run == null ? List.of() : run.retrieved();
            for (int k : ks) {
                hitSum.merge(k, Scorer.hit(q, got, k) ? 1.0 : 0.0, Double::sum);
                recallSum.merge(k, Scorer.recall(q, got, k), Double::sum);
            }
            rr += Scorer.reciprocalRank(q, got);
            if (Scorer.hasRange(q)) {
                nRange++;
                overlap += Scorer.rangeOverlap(q, got, finalK) ? 1 : 0;
            }
        }
        int n = positives.size();
        for (int k : ks) {
            hit.put(k, n == 0 ? Double.NaN : hitSum.get(k) / n);
            recall.put(k, n == 0 ? Double.NaN : recallSum.get(k) / n);
        }
        return new RetrievalMetrics(n, errors, hit, recall, n == 0 ? Double.NaN : rr / n, nRange,
                nRange == 0 ? Double.NaN : overlap / nRange);
    }

    public static AnswerMetrics answers(List<Question> questions, Map<String, QuestionRun> runs) {
        int pos = 0;
        int neg = 0;
        int correctRefusals = 0;
        int falseRefusals = 0;
        int eligible = 0;
        int citationHits = 0;
        int pointQs = 0;
        double coverageSum = 0;
        int errors = 0;
        long in = 0;
        long out = 0;
        double cost = 0;
        List<Long> millis = new ArrayList<>();
        for (Question q : questions) {
            QuestionRun run = runs.get(q.id());
            AnswerRun a = run == null ? null : run.answer();
            if (a == null) {
                errors++;
                continue; // no answer measured for this question: it is not scored either way
            }
            millis.add(a.millis());
            in += a.inputTokens();
            out += a.outputTokens();
            cost += a.costUsd();
            if (q.negative()) {
                neg++;
                if (!a.grounded()) {
                    correctRefusals++;
                }
                continue;
            }
            pos++;
            if (!a.grounded()) {
                falseRefusals++;
                continue;
            }
            eligible++;
            Set<String> expected = new HashSet<>();
            q.expectedFiles().forEach(f -> expected.add(Scorer.normalizePath(f.path())));
            if (a.citedPaths().stream().map(Scorer::normalizePath).anyMatch(expected::contains)) {
                citationHits++;
            }
            if (!q.answerPoints().isEmpty()) {
                pointQs++;
                coverageSum += coverage(q.answerPoints(), a.text());
            }
        }
        return new AnswerMetrics(pos, neg, neg == 0 ? Double.NaN : (double) correctRefusals / neg,
                pos == 0 ? Double.NaN : (double) falseRefusals / pos, eligible,
                eligible == 0 ? Double.NaN : (double) citationHits / eligible, pointQs,
                pointQs == 0 ? Double.NaN : coverageSum / pointQs, Stats.percentile(millis, 50),
                Stats.percentile(millis, 95), in, out, cost, errors);
    }

    /** Share of the expected phrases that occur verbatim (case and whitespace ignored). Lexical, not semantic. */
    public static double coverage(List<String> points, String answer) {
        if (points.isEmpty()) {
            return Double.NaN;
        }
        String a = normalize(answer);
        long found = points.stream().filter(p -> a.contains(normalize(p))).count();
        return (double) found / points.size();
    }

    static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /** Retrieval latency of every question run in every repeat, for p50/p95. */
    public static List<Long> retrievalMillis(List<List<QuestionRun>> repeats, Set<String> ids) {
        List<Long> out = new ArrayList<>();
        for (List<QuestionRun> rep : repeats) {
            for (QuestionRun r : rep) {
                if (ids.contains(r.questionId()) && r.error() == null) {
                    out.add(r.retrievalMillis());
                }
            }
        }
        return out;
    }
}
