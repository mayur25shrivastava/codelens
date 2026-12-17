package com.codelens.qa;

import com.codelens.auth.CurrentUserProvider;
import com.codelens.qa.QaDtos.AskRequest;
import com.codelens.qa.QaDtos.ConversationDetail;
import com.codelens.qa.QaDtos.ConversationResponse;
import com.codelens.qa.QaDtos.CreateConversationRequest;
import com.codelens.qa.QaDtos.MessageResponse;
import com.codelens.common.config.CodeLensProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The message endpoint answers JSON by default and streams Server-Sent Events when the client sends
 * {@code Accept: text/event-stream}. Validation errors (400/404/409/429) are returned as normal JSON errors
 * before any stream starts, so the client can show them without parsing SSE.
 */
@RestController
@RequestMapping("/api")
public class QaController {

    private static final long HEARTBEAT_SECONDS = 15;

    private final QaService qa;
    private final CurrentUserProvider currentUser;
    private final ExecutorService executor;
    private final ScheduledExecutorService heartbeat;
    private final ObjectMapper json;
    private final long streamTimeoutMs;

    public QaController(QaService qa, CurrentUserProvider currentUser,
                        @Qualifier("streamExecutor") ExecutorService executor,
                        @Qualifier("sseHeartbeat") ScheduledExecutorService heartbeat,
                        ObjectMapper json, CodeLensProperties props) {
        this.qa = qa;
        this.currentUser = currentUser;
        this.executor = executor;
        this.heartbeat = heartbeat;
        this.json = json;
        this.streamTimeoutMs = Math.max(300L, props.llm().timeoutSeconds() * 3L) * 1000L;
    }

    @PostMapping("/repos/{repoId}/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse create(@PathVariable UUID repoId,
                                       @Valid @RequestBody(required = false) CreateConversationRequest body) {
        return qa.createConversation(currentUser.currentUserId(), repoId, body == null ? null : body.title());
    }

    @GetMapping("/repos/{repoId}/conversations")
    public List<ConversationResponse> list(@PathVariable UUID repoId) {
        return qa.list(currentUser.currentUserId(), repoId);
    }

    @GetMapping("/conversations/{id}")
    public ConversationDetail get(@PathVariable UUID id) {
        return qa.get(currentUser.currentUserId(), id);
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        qa.delete(currentUser.currentUserId(), id);
    }

    @PostMapping("/conversations/{id}/messages")
    public Object ask(@PathVariable UUID id, @Valid @RequestBody AskRequest body,
                      @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String accept) {
        UUID userId = currentUser.currentUserId();
        if (accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE)) {
            return stream(userId, id, body.content());
        }
        return qa.ask(userId, id, body.content());
    }

    private SseEmitter stream(UUID userId, UUID conversationId, String content) {
        QaService.Prepared prepared = qa.prepare(userId, conversationId, content); // throws -> JSON error, no stream

        SseEmitter emitter = new SseEmitter(streamTimeoutMs);
        SseAnswerStream out = new SseAnswerStream(emitter, json);
        emitter.onCompletion(out::markClosed);
        emitter.onTimeout(out::markClosed);
        emitter.onError(t -> out.markClosed());

        Map<String, String> mdc = MDC.getCopyOfContextMap();
        ScheduledFuture<?> ping = heartbeat.scheduleAtFixedRate(out::ping, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS,
                TimeUnit.SECONDS);
        try {
            executor.execute(() -> {
                if (mdc != null) {
                    MDC.setContextMap(mdc);
                }
                try {
                    qa.answerStreaming(prepared, out, out::isClosed);
                } finally {
                    ping.cancel(false);
                    out.complete();
                    MDC.clear();
                }
            });
        } catch (RuntimeException e) { // e.g. executor shut down: do not leak the slot or the heartbeat
            ping.cancel(false);
            prepared.release();
            throw e;
        }
        return emitter;
    }
}
