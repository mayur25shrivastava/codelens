package com.codelens.common.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Thread-safe writer for one SseEmitter (a heartbeat thread and a worker thread both write). Payloads are
 * serialised here and sent as strings, so the wire format does not depend on message-converter selection.
 * A failed write means the client went away: the sender is marked closed so producers can stop.
 */
public final class SseSender {

    private static final Logger log = LoggerFactory.getLogger(SseSender.class);

    private final SseEmitter emitter;
    private final ObjectMapper json;
    private volatile boolean closed;

    public SseSender(SseEmitter emitter, ObjectMapper json) {
        this.emitter = emitter;
        this.json = json;
    }

    public boolean isClosed() {
        return closed;
    }

    public void markClosed() {
        closed = true;
    }

    public void send(String event, Object payload) {
        if (closed) {
            return;
        }
        synchronized (this) {
            try {
                emitter.send(SseEmitter.event().name(event).data(json.writeValueAsString(payload)));
            } catch (JsonProcessingException e) {
                log.error("Could not serialise SSE event {}", event, e);
                closed = true;
            } catch (IOException | IllegalStateException e) {
                closed = true;
            }
        }
    }

    /** SSE comment line; keeps proxies from closing an idle connection. */
    public void ping() {
        if (closed) {
            return;
        }
        synchronized (this) {
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException e) {
                closed = true;
            }
        }
    }

    public void complete() {
        synchronized (this) {
            try {
                emitter.complete();
            } catch (RuntimeException e) {
                log.debug("emitter already completed");
            }
        }
    }
}
