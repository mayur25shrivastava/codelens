package com.codelens.ratelimit;

import com.codelens.common.error.RateLimitedException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Component;

/**
 * Keyed token buckets held in memory, so limits are per server instance (ADR-010). The key carries the category
 * ("ask:userId"), so one limiter serves every limit; the first use of a key fixes its rate.
 */
@Component
public class RateLimiter {

    private static final int SWEEP_EVERY = 1024;

    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();
    private final LongSupplier nanoClock;

    public RateLimiter() {
        this(System::nanoTime);
    }

    /** For tests: inject a fake clock. */
    public RateLimiter(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /** Takes a token. Returns 0 when allowed, otherwise the whole seconds (at least 1) until a retry can succeed. */
    public long tryAcquire(String key, int perMinute) {
        long now = nanoClock.getAsLong();
        if (calls.incrementAndGet() % SWEEP_EVERY == 0) {
            buckets.values().removeIf(b -> b.isFull(now)); // idle keys cost nothing to forget: a new bucket starts full
        }
        long waitNanos = buckets.computeIfAbsent(key, k -> new TokenBucket(perMinute, now)).tryConsume(now);
        return waitNanos == 0 ? 0 : Math.max(1, (waitNanos + 999_999_999L) / 1_000_000_000L);
    }

    public void acquireOrThrow(String key, int perMinute) {
        long wait = tryAcquire(key, perMinute);
        if (wait > 0) {
            throw new RateLimitedException("RATE_LIMITED", "Too many requests. Try again in " + wait + " seconds.", wait);
        }
    }

    int size() {
        return buckets.size();
    }
}
