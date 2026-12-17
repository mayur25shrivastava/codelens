package com.codelens.qa;

import com.codelens.common.web.SseSender;
import com.codelens.qa.QaDtos.Usage;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Writes answer events to an SseEmitter. A closed sender means the client went away: generation should stop. */
final class SseAnswerStream implements AnswerStream {

    private final SseSender sender;

    SseAnswerStream(SseEmitter emitter, ObjectMapper json) {
        this.sender = new SseSender(emitter, json);
    }

    boolean isClosed() {
        return sender.isClosed();
    }

    void markClosed() {
        sender.markClosed();
    }

    void ping() {
        sender.ping();
    }

    void complete() {
        sender.complete();
    }

    @Override
    public void start(UUID conversationId, UUID userMessageId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("conversationId", conversationId);
        m.put("userMessageId", userMessageId);
        sender.send("start", m);
    }

    @Override
    public void token(String text) {
        sender.send("token", Map.of("text", text));
    }

    @Override
    public void citations(List<Citation> citations, int dropped, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("citations", citations);
        m.put("dropped", dropped);
        m.put("text", text);
        sender.send("citations", m);
    }

    @Override
    public void done(UUID messageId, Usage usage, int latencyMs, boolean grounded, String status) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("messageId", messageId);
        m.put("usage", usage);
        m.put("latencyMs", latencyMs);
        m.put("grounded", grounded);
        m.put("status", status);
        sender.send("done", m);
    }

    @Override
    public void error(String code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message);
        sender.send("error", m);
    }
}
