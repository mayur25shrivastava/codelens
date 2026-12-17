package com.codelens.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReindexPlannerTest {

    private static ScannedFile f(String path, String hash) {
        return new ScannedFile(path, "java", "x", hash, 1);
    }

    @Test
    void incrementalIndexesOnlyNewAndChangedAndDeletesRemoved() {
        List<ScannedFile> scanned = List.of(f("a", "1"), f("b", "2-new"), f("c", "3"), f("d", "4"));
        Map<String, String> existing = Map.of("a", "1", "b", "2", "c", "3", "gone", "9", "alsogone", "8");
        ReindexPlan plan = ReindexPlanner.plan(existing, scanned, true);
        assertThat(plan.incremental()).isTrue();
        assertThat(plan.unchanged()).isEqualTo(2);
        assertThat(plan.toIndex()).extracting(ScannedFile::path).containsExactly("b", "d");
        assertThat(plan.toDelete()).containsExactly("alsogone", "gone");
    }

    @Test
    void fullRunIgnoresExistingState() {
        ReindexPlan plan = ReindexPlanner.plan(Map.of("a", "1"), List.of(f("a", "1"), f("b", "2")), false);
        assertThat(plan.incremental()).isFalse();
        assertThat(plan.toIndex()).hasSize(2);
        assertThat(plan.toDelete()).isEmpty();
        assertThat(plan.unchanged()).isZero();
    }

    @Test
    void nothingToDoWhenNothingChanged() {
        ReindexPlan plan = ReindexPlanner.plan(Map.of("a", "1"), List.of(f("a", "1")), true);
        assertThat(plan.toIndex()).isEmpty();
        assertThat(plan.toDelete()).isEmpty();
        assertThat(plan.unchanged()).isEqualTo(1);
    }
}
