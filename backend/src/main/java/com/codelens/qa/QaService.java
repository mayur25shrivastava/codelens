package com.codelens.qa;

import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.ApiException;
import com.codelens.common.error.CodeLensException;
import com.codelens.llm.ChatMessage;
import com.codelens.llm.ChatResult;
import com.codelens.llm.EmbeddingBatcher;
import com.codelens.llm.LlmService;
import com.codelens.qa.QaDtos.ConversationDetail;
import com.codelens.qa.QaDtos.ConversationResponse;
import com.codelens.qa.QaDtos.MessageResponse;
import com.codelens.qa.QaDtos.Usage;
import com.codelens.repo.RepoRepository;
import com.codelens.repo.RepoRow;
import com.codelens.retrieval.RetrievedChunk;
import com.codelens.observability.AppMetrics;
import com.codelens.retrieval.RetrievalResult;
import com.codelens.retrieval.Retriever;
import com.codelens.usage.PricingService;
import com.codelens.usage.QuotaService;
import com.codelens.usage.UsageRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Phase 3 pipeline: embed question -> vector top-k -> gate -> prompt -> LLM -> validate citations -> persist. */
@Service
public class QaService {

    private static final Logger log = LoggerFactory.getLogger(QaService.class);
    private static final TypeReference<List<Citation>> CITATIONS = new TypeReference<>() {};

    private final ConversationRepository conversations;
    private final RepoRepository repos;
    private final EmbeddingBatcher embeddings;
    private final Retriever retriever;
    private final LlmService llm;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final CodeLensProperties.Retrieval cfg;
    private final Semaphore slots;
    private final QuotaService quotas;
    private final UsageRepository usageLedger;
    private final PricingService pricing;
    private final AppMetrics metrics;

    public QaService(ConversationRepository conversations, RepoRepository repos, EmbeddingBatcher embeddings,
                     Retriever retriever, LlmService llm, ObjectMapper json, TransactionTemplate tx,
                     CodeLensProperties props, QuotaService quotas, UsageRepository usageLedger,
                     PricingService pricing, AppMetrics metrics) {
        this.quotas = quotas;
        this.usageLedger = usageLedger;
        this.pricing = pricing;
        this.metrics = metrics;
        this.conversations = conversations;
        this.repos = repos;
        this.embeddings = embeddings;
        this.retriever = retriever;
        this.llm = llm;
        this.json = json;
        this.tx = tx;
        this.cfg = props.retrieval();
        this.slots = new Semaphore(props.llm().maxConcurrentRequests());
    }

    public ConversationResponse createConversation(UUID userId, UUID repoId, String title) {
        RepoRow repo = repos.findForUser(userId, repoId).orElseThrow(() -> notFound("Repository"));
        if (!"READY".equals(repo.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "REPO_NOT_READY", "The repository is not indexed yet.");
        }
        String t = title == null || title.isBlank() ? null : title.strip();
        UUID id = conversations.insertConversation(userId, repoId, t);
        return ConversationResponse.from(conversations.findForUser(userId, id).orElseThrow());
    }

    public List<ConversationResponse> list(UUID userId, UUID repoId) {
        repos.findForUser(userId, repoId).orElseThrow(() -> notFound("Repository"));
        return conversations.listForRepo(userId, repoId).stream().map(ConversationResponse::from).toList();
    }

    public ConversationDetail get(UUID userId, UUID conversationId) {
        ConversationRow c = conversations.findForUser(userId, conversationId).orElseThrow(() -> notFound("Conversation"));
        List<MessageResponse> messages = conversations.listMessages(c.id()).stream().map(this::toResponse).toList();
        return new ConversationDetail(c.id(), c.repoId(), c.title(), messages);
    }

    public void delete(UUID userId, UUID conversationId) {
        if (!conversations.deleteForUser(userId, conversationId)) {
            throw notFound("Conversation");
        }
    }

    /** A validated question plus a reserved LLM slot. Always release() it, whatever happens next. */
    public record Prepared(UUID userId, UUID conversationId, UUID repoId, String question, List<ChatMessage> history, Slot slot) {
        public void release() {
            slot.close();
        }
    }

    /** One of maxConcurrentRequests permits; close() is idempotent. */
    public static final class Slot implements AutoCloseable {
        private final Semaphore semaphore;
        private final AtomicBoolean released = new AtomicBoolean();

        Slot(Semaphore semaphore) {
            this.semaphore = semaphore;
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                semaphore.release();
            }
        }
    }

    /** Validates the question, checks ownership and repo state, reads history and reserves a slot (429 if none). */
    public Prepared prepare(UUID userId, UUID conversationId, String rawQuestion) {
        String question = rawQuestion == null ? "" : rawQuestion.strip();
        if (question.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The question must not be empty.");
        }
        if (question.length() > cfg.maxQuestionChars()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "The question is longer than " + cfg.maxQuestionChars() + " characters.");
        }

        quotas.checkCanAsk(userId);
        ConversationRow conv = conversations.findForUser(userId, conversationId).orElseThrow(() -> notFound("Conversation"));
        RepoRow repo = repos.findForUser(userId, conv.repoId()).orElseThrow(() -> notFound("Repository"));
        if (!"READY".equals(repo.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "REPO_NOT_READY", "The repository is not indexed yet.");
        }
        if (!embeddings.modelName().equals(repo.embeddingModel())) {
            throw new ApiException(HttpStatus.CONFLICT, "EMBEDDING_MODEL_MISMATCH",
                    "This repository was indexed with a different embedding model. Re-index it.");
        }
        List<ChatMessage> history = cfg.historyMessages() == 0
                ? List.of()
                : HistoryBuilder.build(conversations.listMessages(conv.id()), cfg.historyMessages(),
                        cfg.historyMaxChars());

        // Last step, so nothing after it can throw and leak the permit.
        if (!slots.tryAcquire()) {
            throw new com.codelens.common.error.RateLimitedException("RATE_LIMITED",
                    "Too many questions are being answered right now. Try again shortly.", 3);
        }
        return new Prepared(userId, conv.id(), repo.id(), question, history, new Slot(slots));
    }

    /** Blocking (non-streaming) answer. */
    public MessageResponse ask(UUID userId, UUID conversationId, String rawQuestion) {
        Prepared p = prepare(userId, conversationId, rawQuestion);
        try {
            return answer(p);
        } finally {
            p.release();
        }
    }

    private MessageResponse answer(Prepared p) {
        long t0 = System.nanoTime();
        PromptBuilder.Prompt prompt = retrieve(p);
        String answerText = PromptBuilder.NOT_FOUND;
        List<Citation> citations = List.of();
        boolean grounded = false;
        Usage usage = new Usage(0, 0, "none");
        String outcome = "not_found";
        if (prompt != null) {
            long g0 = System.nanoTime();
            ChatResult result = llm.chat(prompt.system(), prompt.messages());
            metrics.generation(System.nanoTime() - g0);
            outcome = "answered";
            CitationValidator.Validated v = CitationValidator.validate(result.text(), prompt.sources());
            answerText = v.text();
            citations = v.citations();
            grounded = v.grounded();
            usage = priced(result);
            if (v.dropped() > 0) {
                log.warn("Dropped {} invalid citation marker(s) from the model answer", v.dropped());
            }
        }
        int latencyMs = (int) ((System.nanoTime() - t0) / 1_000_000);
        UUID assistantId = UUID.randomUUID();
        saveUserMessage(p, UUID.randomUUID(), assistantId, answerText, citations, usage, grounded, latencyMs);
        recordUsage(p, usage, outcome);
        return conversations.listMessages(p.conversationId()).stream()
                .filter(m -> m.id().equals(assistantId)).findFirst().map(this::toResponse).orElseThrow();
    }

    /**
     * Streamed answer. Saves the question first, then streams tokens to {@code out}. If {@code cancelled} turns true
     * (client closed the stream) generation stops and the partial text is saved as CANCELLED. If the provider fails
     * after some tokens, the partial text is saved as FAILED. Never holds a DB connection while streaming.
     * Releases the slot of {@code p}.
     */
    public void answerStreaming(Prepared p, AnswerStream out, BooleanSupplier cancelled) {
        long t0 = System.nanoTime();
        UUID userMessageId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        StringBuilder partial = new StringBuilder();
        String[] outcome = {"failed"};
        Usage[] used = {new Usage(0, 0, "none")};
        try {
            tx.executeWithoutResult(s -> {
                conversations.insertMessage(userMessageId, p.conversationId(), "user", p.question(), "[]", null, null,
                        null, "COMPLETE");
                conversations.setTitleIfBlank(p.conversationId(), titleFrom(p.question()));
            });
            out.start(p.conversationId(), userMessageId);

            PromptBuilder.Prompt prompt = retrieve(p);
            if (prompt == null) {
                outcome[0] = "not_found";
                out.token(PromptBuilder.NOT_FOUND);
                finishStreaming(p, out, assistantId, PromptBuilder.NOT_FOUND, List.of(), 0, new Usage(0, 0, "none"),
                        false, t0);
                return;
            }
            if (cancelled.getAsBoolean()) {
                outcome[0] = "cancelled";
                return;
            }

            boolean[] stopped = {false};
            long g0 = System.nanoTime();
            ChatResult result = llm.streamChat(prompt.system(), prompt.messages(), token -> {
                if (cancelled.getAsBoolean()) {
                    stopped[0] = true;
                    return false;
                }
                partial.append(token);
                out.token(token);
                return true;
            });

            metrics.generation(System.nanoTime() - g0);
            if (stopped[0]) {
                outcome[0] = "cancelled";
                savePartial(p, assistantId, partial.toString(), "CANCELLED", t0);
                return;
            }
            CitationValidator.Validated v = CitationValidator.validate(result.text(), prompt.sources());
            if (v.dropped() > 0) {
                log.warn("Dropped {} invalid citation marker(s) from the model answer", v.dropped());
            }
            used[0] = priced(result);
            outcome[0] = "answered";
            finishStreaming(p, out, assistantId, v.text(), v.citations(), v.dropped(), used[0], v.grounded(), t0);
        } catch (CodeLensException e) {
            log.warn("Streaming answer failed: {} {}", e.code(), e.getMessage());
            savePartial(p, assistantId, partial.toString(), "FAILED", t0);
            out.error(e.code(), e.getMessage());
        } catch (RuntimeException e) {
            log.error("Streaming answer failed unexpectedly", e);
            savePartial(p, assistantId, partial.toString(), "FAILED", t0);
            out.error("INTERNAL_ERROR", "Something went wrong while answering.");
        } finally {
            recordUsage(p, used[0], outcome[0]);
            p.release();
        }
    }

    private Usage priced(ChatResult r) {
        return new Usage(r.inputTokens(), r.outputTokens(), r.model(),
                pricing.cost(r.model(), r.inputTokens(), r.outputTokens()));
    }

    /** Ledger row (feeds quotas and the usage page) plus metrics. Best effort: never breaks an answer. */
    private void recordUsage(Prepared p, Usage u, String outcome) {
        metrics.question(outcome);
        if (u.inputTokens() + u.outputTokens() > 0) {
            metrics.tokens(u.model(), u.inputTokens(), u.outputTokens());
            metrics.cost(u.model(), u.costUsd());
        }
        try {
            usageLedger.record(p.userId(), u.inputTokens(), u.outputTokens(), u.model(), u.costUsd(), outcome);
        } catch (RuntimeException e) {
            log.warn("Could not record usage", e);
        }
    }

    private void finishStreaming(Prepared p, AnswerStream out, UUID assistantId, String text, List<Citation> citations,
                                 int dropped, Usage usage, boolean grounded, long t0) {
        int latencyMs = (int) ((System.nanoTime() - t0) / 1_000_000);
        conversations.insertMessage(assistantId, p.conversationId(), "assistant", text, write(citations), write(usage),
                grounded, latencyMs, "COMPLETE");
        out.citations(citations, dropped, text);
        out.done(assistantId, usage, latencyMs, grounded, "COMPLETE");
    }

    /** Best effort: saving a partial answer must never mask the original outcome. Blank partials are not saved. */
    private void savePartial(Prepared p, UUID assistantId, String text, String status, long t0) {
        if (text.isBlank()) {
            return;
        }
        try {
            int latencyMs = (int) ((System.nanoTime() - t0) / 1_000_000);
            conversations.insertMessage(assistantId, p.conversationId(), "assistant", text, "[]", null, null, latencyMs,
                    status);
        } catch (RuntimeException e) {
            log.warn("Could not save the {} partial answer", status, e);
        }
    }

    /** Embeds the question and searches. Returns the prompt, or null when nothing relevant was found (gate). */
    private PromptBuilder.Prompt retrieve(Prepared p) {
        long r0 = System.nanoTime();
        RetrievalResult r = retriever.retrieve(p.repoId(), p.question(), p.history());
        metrics.retrieval(System.nanoTime() - r0);
        List<RetrievedChunk> hits = r.chunks();
        boolean weak = hits.isEmpty() || (cfg.minSimilarity() > 0 && r.bestSimilarity() < cfg.minSimilarity());
        if (weak) {
            log.info("Confidence gate: no LLM call (hits={}, best vector similarity={})", hits.size(),
                    r.bestSimilarity());
            return null;
        }
        List<RetrievedChunk> packed = ContextPacker.pack(hits, cfg.contextMaxChars());
        return PromptBuilder.build(p.question(), p.history(), packed);
    }

    /** Saves the user question and the finished assistant answer in one transaction (blocking path). */
    private void saveUserMessage(Prepared p, UUID userMessageId, UUID assistantId, String answer, List<Citation> citations,
                                 Usage usage, boolean grounded, int latencyMs) {
        String citationsJson = write(citations);
        String usageJson = write(usage);
        tx.executeWithoutResult(s -> {
            conversations.insertMessage(userMessageId, p.conversationId(), "user", p.question(), "[]", null, null, null,
                    "COMPLETE");
            conversations.insertMessage(assistantId, p.conversationId(), "assistant", answer, citationsJson, usageJson,
                    grounded, latencyMs, "COMPLETE");
            conversations.setTitleIfBlank(p.conversationId(), titleFrom(p.question()));
        });
    }

    private MessageResponse toResponse(MessageRow m) {
        List<Citation> citations = List.of();
        Usage usage = null;
        try {
            if (m.citationsJson() != null) {
                citations = json.readValue(m.citationsJson(), CITATIONS);
            }
            if (m.usageJson() != null) {
                usage = json.readValue(m.usageJson(), Usage.class);
            }
        } catch (JsonProcessingException e) {
            log.warn("Could not parse stored JSON for message {}", m.id());
        }
        return new MessageResponse(m.id(), m.role(), m.content(), citations, usage, m.grounded(), m.latencyMs(),
                m.status(), m.createdAt() == null ? null : m.createdAt().toInstant());
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise JSON", e);
        }
    }

    private static String titleFrom(String question) {
        String oneLine = question.replaceAll("\\s+", " ");
        return oneLine.length() <= 60 ? oneLine : oneLine.substring(0, 57) + "...";
    }

    private static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found.");
    }
}
