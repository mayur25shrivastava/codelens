package com.codelens.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** All CodeLens tunables live under the "codelens" prefix (see docs/REPO_STRUCTURE.md). */
@Validated
@ConfigurationProperties(prefix = "codelens")
public record CodeLensProperties(
        @DefaultValue("0.1.0") String version,
        @Valid @NotNull @DefaultValue Auth auth,
        @Valid @NotNull @DefaultValue Embedding embedding,
        @Valid @NotNull @DefaultValue Llm llm,
        @Valid @NotNull @DefaultValue Retrieval retrieval,
        @Valid @NotNull @DefaultValue Chunking chunking,
        @Valid @NotNull @DefaultValue Ingestion ingestion,
        @Valid @NotNull @DefaultValue Limits limits,
        @Valid @NotNull @DefaultValue Pricing pricing) {

    /**
     * mode "jwt" (default): register/login, bearer access tokens, rotating refresh cookie. mode "dev": no login, every
     * request acts as one fixed dev user; for local single-user use and the older tests only, never for a public server.
     * jwtSecret has no default on purpose: in jwt mode the app refuses to start without one of at least 32 characters.
     * metricsPassword protects /actuator/prometheus with HTTP basic (user "prometheus"); empty = endpoint stays closed.
     */
    public record Auth(
            @DefaultValue("jwt") String mode,
            @DefaultValue("") String jwtSecret,
            @Min(1) @DefaultValue("15") int accessTtlMinutes,
            @Min(1) @DefaultValue("14") int refreshTtlDays,
            @DefaultValue("true") boolean registrationOpen,
            @DefaultValue("false") boolean cookieSecure,
            @DefaultValue("") String metricsPassword) {}

    /**
     * Request rate limits (per minute, token bucket, in memory so per instance) and daily quotas per user.
     * authPerMinute is per client address. A quota of 0 switches that quota off.
     */
    public record Limits(
            @Min(1) @DefaultValue("10") int authPerMinute,
            @Min(1) @DefaultValue("10") int askPerMinute,
            @Min(1) @DefaultValue("20") int writePerMinute,
            @Min(1) @DefaultValue("300") int readPerMinute,
            @Min(0) @DefaultValue("10") int maxReposPerUser,
            @Min(0) @DefaultValue("200") int maxQuestionsPerDay,
            @Min(0) @DefaultValue("300000") long maxTokensPerDay) {}

    /** Prices in USD per million tokens for the chat models you actually use. Unlisted models (local ones) cost 0. */
    public record Pricing(@DefaultValue List<ModelPrice> models) {
        public record ModelPrice(String model, double inputPerMillion, double outputPerMillion) {}
    }

    /**
     * provider: ollama (default) | openai | fake. dimensions must match the vector(N) column.
     * The default model name is a placeholder that must be checked against the provider's docs
     * (it is a 768-dimension model on Ollama to the best of my knowledge, NOT verified in this build).
     */
    public record Embedding(
            @DefaultValue("ollama") String provider,
            @DefaultValue("nomic-embed-text") String model,
            @Min(1) @DefaultValue("768") int dimensions,
            @DefaultValue("") String baseUrl,
            @DefaultValue("") String apiKey,
            @Min(1) @DefaultValue("32") int batchSize,
            @Min(0) @DefaultValue("3") int maxRetries,
            @Min(1) @DefaultValue("60") int timeoutSeconds) {}

    /**
     * Chat model. provider: ollama (default) | openai | anthropic | fake. Model names are NOT verified in this
     * build; set the one you actually have (for anthropic and openai there is deliberately no default).
     */
    public record Llm(
            @DefaultValue("ollama") String provider,
            @DefaultValue("llama3.1") String model,
            @DefaultValue("") String baseUrl,
            @DefaultValue("") String apiKey,
            @Min(1) @DefaultValue("1024") int maxOutputTokens,
            @Min(1) @DefaultValue("120") int timeoutSeconds,
            @Min(0) @DefaultValue("2") int maxRetries,
            @Min(1) @DefaultValue("8") int maxConcurrentRequests) {}

    /**
     * minSimilarity is the confidence gate on the best vector hit. 0 disables it (default) because a good
     * threshold depends on the embedding model and must be calibrated with the Phase 9 eval, not guessed.
     */
    public record Retrieval(
            @Min(1) @DefaultValue("8") int topK,
            @DefaultValue("0.0") double minSimilarity,
            @Min(1000) @DefaultValue("21000") int contextMaxChars,
            @Min(1) @DefaultValue("2000") int maxQuestionChars,
            @Min(0) @DefaultValue("6") int historyMessages,
            @DefaultValue("true") boolean hybrid,
            @Min(1) @DefaultValue("30") int vectorCandidates,
            @Min(1) @DefaultValue("30") int keywordCandidates,
            @Min(1) @DefaultValue("60") int rrfK,
            @DefaultValue("1.0") double keywordWeight,
            @DefaultValue("false") boolean rewrite,
            @DefaultValue("false") boolean rerank,
            @Min(2) @DefaultValue("20") int rerankCandidates,
            @Min(100) @DefaultValue("600") int rerankSnippetChars,
            @DefaultValue("true") boolean mergeAdjacent,
            @Min(500) @DefaultValue("6000") int maxMergedChars,
            @Min(0) @DefaultValue("6000") int historyMaxChars,
            @DefaultValue("false") boolean keywordOnly) {}

    public record Chunking(
            @Min(1) @DefaultValue("60") int windowLines,
            @Min(0) @DefaultValue("10") int overlapLines,
            @Min(1) @DefaultValue("2000") int maxChars,
            @DefaultValue("true") boolean javaAst,
            @Min(1) @DefaultValue("5") int smallMethodLines) {}

    /** Hard limits for clone and indexing (docs/SECURITY.md T4). */
    public record Ingestion(
            @Min(1) @DefaultValue("5000") int maxFiles,
            @Min(1) @DefaultValue("204800") long maxFileBytes,
            @Min(1) @DefaultValue("52428800") long maxIndexedBytes,
            @Min(1) @DefaultValue("120") int cloneTimeoutSeconds,
            @Min(1) @DefaultValue("2") int maxConcurrent,
            @Min(1) @DefaultValue("10") int maxActiveJobsPerUser) {}
}
