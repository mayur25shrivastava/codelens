package com.codelens.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codelens.eval.RunResult.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** All data in this file is SYNTHETIC. It checks the harness arithmetic; it says nothing about CodeLens quality. */
class EvalCoreTest {

    private static Question q(String id, Category c, List<Question.ExpectedFile> f, boolean verified) {
        return new Question(id, "q " + id, c, f, List.of(), List.of(), verified, "");
    }

    private static Question.ExpectedFile ef(String p) {
        return new Question.ExpectedFile(p, null, null);
    }

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            r.put((String) kv[i], kv[i + 1]);
        }
        return r;
    }

    @Test
    void parserAcceptsGoodAndRejectsBad() {
        var qs = QuestionParser.parse(List.of(
                m("id", "a", "question", "Where?", "category", "locate",
                        "expected_files", List.of(m("path", "./src/A.java", "lines", List.of(10, 20))), "verified", true),
                m("id", "n", "question", "No?", "category", "negative")));
        assertThat(qs).hasSize(2);
        assertThat(qs.get(0).expectedFiles().get(0).path()).isEqualTo("src/A.java");
        assertThat(qs.get(1).negative()).isTrue();
        assertThat(QuestionParser.parse(List.of())).isEmpty();
        assertThatThrownBy(() -> QuestionParser.parse(List.of(m("id", "a", "question", "x", "category", "locate"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QuestionParser.parse(List.of(
                m("id", "a", "question", "x", "category", "negative"), m("id", "a", "question", "y", "category", "negative"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void scorerRanksHitsAndRanges() {
        Question loc = new Question("l", "t", Category.LOCATE, List.of(new Question.ExpectedFile("src/A.java", 10, 20)),
                List.of(), List.of(), true, "");
        List<Retrieved> r = List.of(new Retrieved("src/B.java", 1, 5), new Retrieved("./src/A.java", 18, 30));
        assertThat(Scorer.firstRelevantRank(loc, r)).isEqualTo(2);
        assertThat(Scorer.hit(loc, r, 1)).isFalse();
        assertThat(Scorer.hit(loc, r, 2)).isTrue();
        assertThat(Scorer.reciprocalRank(loc, r)).isEqualTo(0.5);
        assertThat(Scorer.rangeOverlap(loc, r, 2)).isTrue();
        assertThat(Scorer.rangeOverlap(loc, List.of(new Retrieved("src/A.java", 30, 40)), 1)).isFalse();
    }

    @Test
    void aggregatorExcludesNegativesAndCountsErrorsAsMisses() {
        Question p1 = q("p1", Category.LOCATE, List.of(ef("a")), true);
        Question p2 = q("p2", Category.EXPLAIN, List.of(ef("b")), true);
        Question p3 = q("p3", Category.LOCATE, List.of(ef("c")), true);
        Question neg = q("n1", Category.NEGATIVE, List.of(), true);
        Map<String, QuestionRun> runs = new LinkedHashMap<>();
        runs.put("p1", new QuestionRun("p1", List.of(new Retrieved("a", 1, 2)), 10, null, null));
        runs.put("p2", new QuestionRun("p2", List.of(new Retrieved("x", 1, 2), new Retrieved("b", 1, 2)), 30, null, null));
        runs.put("p3", new QuestionRun("p3", List.of(), 20, null, "boom"));
        runs.put("n1", new QuestionRun("n1", List.of(new Retrieved("z", 1, 1)), 999, null, null));
        var rm = Aggregator.retrieval(List.of(p1, p2, p3, neg), runs, 3, List.of(1, 3));
        assertThat(rm.n()).isEqualTo(3);
        assertThat(rm.errors()).isEqualTo(1);
        assertThat(rm.hitAt().get(1)).isEqualTo(1.0 / 3);
        assertThat(rm.hitAt().get(3)).isEqualTo(2.0 / 3);
        assertThat(rm.mrr()).isEqualTo((1.0 + 0.5 + 0.0) / 3);
        assertThat(Aggregator.retrievalMillis(List.of(new ArrayList<>(runs.values())), Set.of("p1", "p2", "p3")))
                .containsExactly(10L, 30L);
    }

    @Test
    void answerMetricsUseRefusalAndLexicalCoverage() {
        Question pa = new Question("pa", "t", Category.EXPLAIN, List.of(ef("a")), List.of("Owner", "pet"), List.of(), true, "");
        Question pb = q("pb", Category.LOCATE, List.of(ef("b")), true);
        Question na = q("na", Category.NEGATIVE, List.of(), true);
        Question nb = q("nb", Category.NEGATIVE, List.of(), true);
        Map<String, QuestionRun> ar = new LinkedHashMap<>();
        ar.put("pa", new QuestionRun("pa", List.of(), 0, new AnswerRun(true, "The OWNER has a   pet.", List.of("a"), 100, 20, 0.01, 500), null));
        ar.put("pb", new QuestionRun("pb", List.of(), 0, new AnswerRun(false, "nf", List.of(), 50, 5, 0.0, 300), null));
        ar.put("na", new QuestionRun("na", List.of(), 0, new AnswerRun(false, "nf", List.of(), 10, 2, 0.0, 100), null));
        ar.put("nb", new QuestionRun("nb", List.of(), 0, new AnswerRun(true, "made up", List.of("q"), 10, 2, 0.0, 200), null));
        var am = Aggregator.answers(List.of(pa, pb, na, nb), ar);
        assertThat(am.correctRefusalRate()).isEqualTo(0.5);
        assertThat(am.falseRefusalRate()).isEqualTo(0.5);
        assertThat(am.pointCoverage()).isEqualTo(1.0);
        assertThat(am.inputTokens()).isEqualTo(170);
        assertThat(Aggregator.answers(List.of(pa, na), Map.of()).errors()).isEqualTo(2);
    }

    @Test
    void matrixOverlaysBaselineAndRejectsBadValues() {
        var cfgs = ConfigMatrix.parse(m("baseline", m("chunker", "line", "header", true, "search", "vector", "k", 8),
                "variations", List.of(m("name", "k3", "k", 3), m("name", "rr", "rerank", true))));
        assertThat(cfgs).extracting(EvalConfig::name).containsExactly("baseline", "k3", "rr");
        assertThat(cfgs.get(1).chunker()).isEqualTo("line");
        assertThat(cfgs.get(2).nondeterministic()).isTrue();
        assertThatThrownBy(() -> ConfigMatrix.parse(m("baseline", m("chunker", "line", "k", 8),
                "variations", List.of(m("name", "x", "search", "bogus")))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void planCountsOnlyLlmCalls() {
        EvalConfig base = new EvalConfig("b", "line", true, "vector", false, false, 8, true);
        EvalConfig rr = new EvalConfig("r", "line", true, "vector", true, false, 8, true);
        Question p = q("p", Category.LOCATE, List.of(ef("a")), true);
        Question n = q("n", Category.NEGATIVE, List.of(), true);
        assertThat(EvalPlan.estimateLlmCalls(List.of(base), List.of(p, n), false, 3)).isZero();
        assertThat(EvalPlan.estimateLlmCalls(List.of(rr), List.of(p, n), false, 3)).isEqualTo(3);
        assertThat(EvalPlan.estimateLlmCalls(List.of(base), List.of(p, n), true, 3)).isEqualTo(2);
    }

    @Test
    void reportRoundTripsThroughJsonAndKeepsUnverifiedOutOfHeadline() throws Exception {
        Question p1 = q("p1", Category.LOCATE, List.of(ef("a")), true);
        Question u1 = q("u1", Category.LOCATE, List.of(ef("a")), false);
        EvalConfig base = new EvalConfig("baseline", "line", true, "vector", false, false, 8, true);
        List<QuestionRun> runs = List.of(
                new QuestionRun("p1", List.of(new Retrieved("a", 1, 2)), 10, null, null),
                new QuestionRun("u1", List.of(), 7, null, null));
        RunResult res = new RunResult(new Meta("synthetic", "local", "abc", "2026-01-01T00:00:00Z", "p", "m", 8, "p", "m",
                false, true, 1, "0.9.0"), List.of(p1, u1),
                List.of(new ConfigRun(base, new IndexInfo("line+header", false, 1, 2, 3, "line-v1"), List.of(runs))));
        String md = ReportRenderer.render(res);
        assertThat(md).contains("## NOT headline: unverified questions", "one question moves a hit rate by 100.0 points");
        assertThat(ReportRenderer.render(ResultsIO.fromJson(ResultsIO.toJson(res)))).isEqualTo(md);
        RunResult none = new RunResult(res.meta(), List.of(), res.configs());
        assertThat(ReportRenderer.render(none)).contains("No verified questions were run");
    }
}
