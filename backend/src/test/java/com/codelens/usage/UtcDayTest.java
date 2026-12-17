package com.codelens.usage;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class UtcDayTest {

    @Test
    void countsSecondsToTheNextUtcMidnight() {
        assertThat(UtcDay.secondsUntilNext(Instant.parse("2026-12-06T23:59:30Z"))).isEqualTo(30);
        assertThat(UtcDay.secondsUntilNext(Instant.parse("2026-12-06T00:00:00Z"))).isEqualTo(86400);
        assertThat(UtcDay.secondsUntilNext(Instant.parse("2026-12-31T12:00:00Z"))).isEqualTo(43200);
    }
}
