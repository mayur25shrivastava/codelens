package com.codelens.llm;

import java.util.List;

/**
 * Deterministic stand-in for tests and plumbing checks. It "answers" by citing source 1 (plus a deliberately
 * invalid [9] so validation is exercised) whenever a context was supplied, and refuses otherwise.
 * It does not read the code; never use it for real Q&A. An optional per-token delay lets tests cancel a stream.
 */
public final class FakeLlmService implements LlmService {

    private static final String FILLER = " The fake model keeps talking so that a stream can be cancelled in tests."
            + " It repeats itself a few times to give the test a window."
            + " Nothing here is a real answer about the code.";

    private final long tokenDelayMs;

    public FakeLlmService(long tokenDelayMs) {
        this.tokenDelayMs = tokenDelayMs;
    }

    private static String answerFor(List<ChatMessage> messages) {
        String last = messages.get(messages.size() - 1).content();
        return last.contains("<source id=\"1\"")
                ? "This is a fake answer based on the first retrieved source [1][9]." + FILLER
                : "I couldn't find this in the indexed code.";
    }

    @Override
    public ChatResult chat(String systemPrompt, List<ChatMessage> messages) {
        String text = answerFor(messages);
        return new ChatResult(text, 10, text.length() / 4, "fake-llm");
    }

    @Override
    public ChatResult streamChat(String systemPrompt, List<ChatMessage> messages, TokenSink sink) {
        String text = answerFor(messages);
        StringBuilder sent = new StringBuilder();
        for (String token : text.split("(?<= )")) {
            if (tokenDelayMs > 0) {
                try {
                    Thread.sleep(tokenDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            sent.append(token);
            if (!sink.accept(token)) {
                break;
            }
        }
        return new ChatResult(sent.toString(), 10, sent.length() / 4, "fake-llm");
    }
}
