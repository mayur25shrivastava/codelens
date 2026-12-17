package com.codelens.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Local Ollama chat via POST /api/chat (non-streaming). */
public final class OllamaLlmService implements LlmService {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Msg(String content) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(
            Msg message,
            @JsonProperty("prompt_eval_count") Integer promptEvalCount,
            @JsonProperty("eval_count") Integer evalCount) {}

    private final RestClient client;
    private final String model;
    private final int maxOutputTokens;

    public OllamaLlmService(RestClient client, String model, int maxOutputTokens) {
        this.client = client;
        this.model = model;
        this.maxOutputTokens = maxOutputTokens;
    }

    private Map<String, Object> body(String systemPrompt, List<ChatMessage> messages, boolean stream) {
        List<Map<String, String>> wire = new ArrayList<>();
        wire.add(Map.of("role", "system", "content", systemPrompt));
        for (ChatMessage m : messages) {
            wire.add(Map.of("role", m.role(), "content", m.content()));
        }
        return Map.of(
                "model", model,
                "messages", wire,
                "stream", stream,
                "options", Map.of("temperature", 0, "num_predict", maxOutputTokens));
    }

    @Override
    public ChatResult streamChat(String systemPrompt, List<ChatMessage> messages, TokenSink sink) {
        try {
            StreamOutcome o = client.post().uri("/api/chat").body(body(systemPrompt, messages, true)).exchange((req, res) -> {
                if (res.getStatusCode().isError()) {
                    int s = res.getStatusCode().value();
                    throw new LlmException(s == 429 || s >= 500, "Ollama chat request failed (HTTP " + s + ").");
                }
                try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(res.getBody(), java.nio.charset.StandardCharsets.UTF_8))) {
                    return StreamParsers.ollama(in, sink);
                }
            });
            return new ChatResult(o.text(), o.inputTokens(), o.outputTokens(), "ollama:" + model);
        } catch (ResourceAccessException e) {
            throw new LlmException(true, "Ollama is not reachable at the configured base URL.");
        }
    }

    @Override
    public ChatResult chat(String systemPrompt, List<ChatMessage> messages) {
        Map<String, Object> body = body(systemPrompt, messages, false);
        try {
            Response r = client.post().uri("/api/chat").body(body).retrieve().body(Response.class);
            if (r == null || r.message() == null || r.message().content() == null) {
                throw new LlmException(false, "Ollama returned an empty response.");
            }
            return new ChatResult(r.message().content(),
                    r.promptEvalCount() == null ? 0 : r.promptEvalCount(),
                    r.evalCount() == null ? 0 : r.evalCount(), "ollama:" + model);
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            throw new LlmException(s == 429 || s >= 500, "Ollama chat request failed (HTTP " + s + ").");
        } catch (ResourceAccessException e) {
            throw new LlmException(true, "Ollama is not reachable at the configured base URL.");
        }
    }
}
