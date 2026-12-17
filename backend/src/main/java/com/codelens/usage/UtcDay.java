package com.codelens.usage;

import java.time.Instant;
import java.time.ZoneOffset;

/** Daily quotas reset at 00:00 UTC. */
public final class UtcDay {

    private UtcDay() {}

    /** Whole seconds until the next UTC midnight, at least 1. */
    public static long secondsUntilNext(Instant now) {
        Instant next = now.atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        return Math.max(1, next.getEpochSecond() - now.getEpochSecond());
    }
}
