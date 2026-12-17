package com.codelens.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * OpenAI-compatible chat via POST /v1/chat/completions. Uses "max_tokens", which some newer OpenAI models
 * replace with "max_completion_tokens"; this is unverified against the live API.
 */
public final class OpenAiLlmService implements LlmService {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Msg(String content) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Choice(Msg message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Usage(@JsonProperty("prompt_tokens") Integer promptTokens, @JsonProperty("completion_tokens") Integer completionTokens) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(List<Choice> choices, Usage usage) {}

    private final RestClient client;
    private final String model;
    private final int maxOutputTokens;

    /** The client must already carry the Authorization header and base URL. */
    public OpenAiLlmService(RestClient client, String model, int maxOutputTokens) {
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
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", wire);
        body.put("max_tokens", maxOutputTokens);
        if (stream) {
            body.put("stream", true);
            body.put("stream_options", Map.of("include_usage", true));
        }
        return body;
    }

    @Override
    public ChatResult streamChat(String systemPrompt, List<ChatMessage> messages, TokenSink sink) {
        try {
            StreamOutcome o = client.post().uri("/v1/chat/completions").body(body(systemPrompt, messages, true)).exchange((req, res) -> {
                if (res.getStatusCode().isError()) {
                    int s = res.getStatusCode().value();
                    throw new LlmException(s == 429 || s >= 500, "Model request failed (HTTP " + s + ").");
                }
                try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(res.getBody(), java.nio.charset.StandardCharsets.UTF_8))) {
                    return StreamParsers.openAi(in, sink);
                }
            });
            return new ChatResult(o.text(), o.inputTokens(), o.outputTokens(), "openai:" + model);
        } catch (ResourceAccessException e) {
            throw new LlmException(true, "The model provider is not reachable.");
        }
    }

    @Override
    public ChatResult chat(String systemPrompt, List<ChatMessage> messages) {
        Map<String, Object> body = body(systemPrompt, messages, false);
        try {
            Response r = client.post().uri("/v1/chat/completions").body(body).retrieve().body(Response.class);
            if (r == null || r.choices() == null || r.choices().isEmpty() || r.choices().get(0).message() == null) {
                throw new LlmException(false, "The model provider returned an empty response.");
            }
            Usage u = r.usage();
            return new ChatResult(r.choices().get(0).message().content(),
                    u == null || u.promptTokens() == null ? 0 : u.promptTokens(),
                    u == null || u.completionTokens() == null ? 0 : u.completionTokens(), "openai:" + model);
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            throw new LlmException(s == 429 || s >= 500, "Model request failed (HTTP " + s + ").");
        } catch (ResourceAccessException e) {
            throw new LlmException(true, "The model provider is not reachable.");
        }
    }
}
