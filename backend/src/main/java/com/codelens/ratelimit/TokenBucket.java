package com.codelens.ratelimit;

/** One token bucket: holds up to capacity tokens, refills continuously, each request takes one. Thread-safe. */
final class TokenBucket {

    private final double capacity;
    private final double refillPerNano;
    private double tokens;
    private long lastNanos;

    TokenBucket(int perMinute, long nowNanos) {
        this.capacity = perMinute;
        this.refillPerNano = perMinute / 60.0 / 1_000_000_000.0;
        this.tokens = perMinute;
        this.lastNanos = nowNanos;
    }

    /** Returns 0 if a token was taken, otherwise the nanoseconds until one will be available. */
    synchronized long tryConsume(long nowNanos) {
        refill(nowNanos);
        if (tokens >= 1.0) {
            tokens -= 1.0;
            return 0;
        }
        return (long) Math.ceil((1.0 - tokens) / refillPerNano);
    }

    synchronized boolean isFull(long nowNanos) {
        refill(nowNanos);
        return tokens >= capacity;
    }

    private void refill(long nowNanos) {
        long elapsed = Math.max(0, nowNanos - lastNanos);
        tokens = Math.min(capacity, tokens + elapsed * refillPerNano);
        lastNanos = nowNanos;
    }
}
