package com.codelens.common.error;

/** HTTP 429 that tells the client when to try again (sent as the Retry-After header). */
public class RateLimitedException extends CodeLensException {

    private final long retryAfterSeconds;

    public RateLimitedException(String code, String message, long retryAfterSeconds) {
        super(429, code, message);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
