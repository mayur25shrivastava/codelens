package com.codelens.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProdSettingsTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void safeSettingsHaveNoProblems() {
        assertThat(ProdSettings.problems("jwt", true, "a-long-random-password", SECRET)).isEmpty();
    }

    @Test
    void eachUnsafeSettingIsReported() {
        assertThat(ProdSettings.problems("dev", true, "a-long-random-password", SECRET)).hasSize(1);
        assertThat(ProdSettings.problems("jwt", false, "a-long-random-password", SECRET)).hasSize(1);
        assertThat(ProdSettings.problems("jwt", true, "codelens", SECRET)).hasSize(1);
        assertThat(ProdSettings.problems("jwt", true, "change-me", SECRET)).hasSize(1);
        assertThat(ProdSettings.problems("jwt", true, null, SECRET)).hasSize(1);
        assertThat(ProdSettings.problems("jwt", true, "a-long-random-password", "short")).hasSize(1);
        assertThat(ProdSettings.problems("dev", false, "x", null)).hasSize(4);
    }
}
