package com.codelens.qa;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** API shapes for conversations and messages (docs/API_SPEC.md). */
public final class QaDtos {

    private QaDtos() {}

    public record CreateConversationRequest(@Size(max = 200) String title) {}

    public record AskRequest(@NotBlank String content) {}

    /** costUsd is 0 for models without a configured price (codelens.pricing). */
    public record Usage(int inputTokens, int outputTokens, String model, double costUsd) {
        public Usage(int inputTokens, int outputTokens, String model) {
            this(inputTokens, outputTokens, model, 0.0);
        }
    }

    public record MessageResponse(
            UUID id,
            String role,
            String content,
            List<Citation> citations,
            Usage usage,
            Boolean grounded,
            Integer latencyMs,
            String status,
            Instant createdAt) {}

    public record ConversationResponse(UUID id, UUID repoId, String title, Instant createdAt) {
        static ConversationResponse from(ConversationRow r) {
            return new ConversationResponse(r.id(), r.repoId(), r.title(),
                    r.createdAt() == null ? null : r.createdAt().toInstant());
        }
    }

    public record ConversationDetail(UUID id, UUID repoId, String title, List<MessageResponse> messages) {}
}
