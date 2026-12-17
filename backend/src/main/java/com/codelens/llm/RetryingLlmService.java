package com.codelens.llm;

import java.util.List;
import java.util.function.LongConsumer;

/** Retries transient provider failures (timeouts, 429, 5xx) with exponential backoff. */
public final class RetryingLlmService implements LlmService {

    private static final long BASE_BACKOFF_MS = 1_000;
    private static final long MAX_BACKOFF_MS = 10_000;

    private final LlmService delegate;
    private final int maxRetries;
    private final LongConsumer sleeper;

    public RetryingLlmService(LlmService delegate, int maxRetries) {
        this(delegate, maxRetries, RetryingLlmService::sleepQuietly);
    }

    public RetryingLlmService(LlmService delegate, int maxRetries, LongConsumer sleeper) {
        this.delegate = delegate;
        this.maxRetries = maxRetries;
        this.sleeper = sleeper;
    }

    @Override
    public ChatResult chat(String systemPrompt, List<ChatMessage> messages) {
        int attempt = 0;
        while (true) {
            try {
                return delegate.chat(systemPrompt, messages);
            } catch (LlmException e) {
                if (!e.retryable() || attempt >= maxRetries) {
                    throw e;
                }
                sleeper.accept(Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS << attempt));
                attempt++;
            }
        }
    }

    /** Retries only while nothing has been emitted yet; once the user has seen tokens, a retry would duplicate them. */
    @Override
    public ChatResult streamChat(String systemPrompt, List<ChatMessage> messages, TokenSink sink) {
        int attempt = 0;
        while (true) {
            boolean[] emitted = {false};
            try {
                return delegate.streamChat(systemPrompt, messages, token -> {
                    emitted[0] = true;
                    return sink.accept(token);
                });
            } catch (LlmException e) {
                if (emitted[0] || !e.retryable() || attempt >= maxRetries) {
                    throw e;
                }
                sleeper.accept(Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS << attempt));
                attempt++;
            }
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException(false, "Interrupted while waiting to retry the model call.");
        }
    }
}
