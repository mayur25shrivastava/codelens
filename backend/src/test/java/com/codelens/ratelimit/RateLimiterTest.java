package com.codelens.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codelens.common.error.RateLimitedException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private final AtomicLong clock = new AtomicLong();
    private final RateLimiter limiter = new RateLimiter(clock::get);

    @Test
    void allowsABurstThenTellsWhenToRetryAndRefillsOverTime() {
        for (int i = 0; i < 6; i++) {
            assertThat(limiter.tryAcquire("k", 6)).isZero();
        }
        assertThat(limiter.tryAcquire("k", 6)).isEqualTo(10); // 6 per minute = one per 10 seconds
        clock.addAndGet(5_000_000_000L);
        assertThat(limiter.tryAcquire("k", 6)).isEqualTo(5);
        clock.addAndGet(5_000_000_000L);
        assertThat(limiter.tryAcquire("k", 6)).isZero();
        assertThat(limiter.tryAcquire("k", 6)).isPositive();
    }

    @Test
    void keysAreIndependentAndNeverExceedCapacity() {
        for (int i = 0; i < 6; i++) {
            limiter.tryAcquire("a", 6);
        }
        assertThat(limiter.tryAcquire("b", 6)).isZero();
        clock.addAndGet(3_600_000_000_000L);
        for (int i = 0; i < 6; i++) {
            assertThat(limiter.tryAcquire("a", 6)).isZero();
        }
        assertThat(limiter.tryAcquire("a", 6)).isPositive();
    }

    @Test
    void acquireOrThrowCarriesRetryAfter() {
        limiter.tryAcquire("k", 1);
        assertThatThrownBy(() -> limiter.acquireOrThrow("k", 1)).isInstanceOfSatisfying(RateLimitedException.class, e -> {
            assertThat(e.httpStatus()).isEqualTo(429);
            assertThat(e.code()).isEqualTo("RATE_LIMITED");
            assertThat(e.retryAfterSeconds()).isGreaterThanOrEqualTo(1);
        });
    }

    @Test
    void idleKeysAreForgottenSoMemoryStaysBounded() {
        for (int i = 0; i < 1500; i++) {
            limiter.tryAcquire("u" + i, 60);
        }
        clock.addAndGet(3_600_000_000_000L);
        for (int i = 0; i < 600; i++) {
            limiter.tryAcquire("fresh" + (i % 3), 60);
        }
        assertThat(limiter.size()).isLessThan(1500);
    }
}
