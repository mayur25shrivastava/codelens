package com.codelens.llm;

import java.util.List;

/** Our own chat abstraction; provider adapters sit behind it (docs/TECH_DECISIONS.md ADR-003). */
public interface LlmService {

    /** Single non-streaming completion. */
    ChatResult chat(String systemPrompt, List<ChatMessage> messages);

    /**
     * Streaming completion. Tokens go to the sink as they arrive; if the sink returns false generation stops and the
     * text so far is returned. The default falls back to one non-streaming call delivered as a single token.
     */
    default ChatResult streamChat(String systemPrompt, List<ChatMessage> messages, TokenSink sink) {
        ChatResult r = chat(systemPrompt, messages);
        sink.accept(r.text());
        return r;
    }
}
