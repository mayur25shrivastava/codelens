package com.codelens.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProgressMapperTest {

    @Test
    void earlyStagesHaveFixedValues() {
        assertThat(ProgressMapper.pct(Stage.CLONING, 0, 0)).isEqualTo(2);
        assertThat(ProgressMapper.pct(Stage.SCANNING, 0, 0)).isEqualTo(10);
        assertThat(ProgressMapper.pct(Stage.FINALIZING, 0, 0)).isEqualTo(97);
    }

    @Test
    void embeddingScalesBetween10And95() {
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, 0, 0)).isEqualTo(10);
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, 0, 10)).isEqualTo(10);
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, 5, 10)).isEqualTo(52);
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, 10, 10)).isEqualTo(95);
    }

    @Test
    void outOfRangeInputsAreClampedAndNeverOverflow() {
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, 99, 10)).isEqualTo(95);
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, -3, 10)).isEqualTo(10);
        assertThat(ProgressMapper.pct(Stage.EMBEDDING, Integer.MAX_VALUE, Integer.MAX_VALUE)).isEqualTo(95);
    }

    @Test
    void embeddingNeverGoesBackwards() {
        int last = -1;
        for (int i = 0; i <= 1000; i++) {
            int p = ProgressMapper.pct(Stage.EMBEDDING, i, 1000);
            assertThat(p).isGreaterThanOrEqualTo(last);
            last = p;
        }
    }
}
