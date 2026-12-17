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

/** Anthropic Messages API via POST /v1/messages. The client must carry x-api-key and anthropic-version headers. */
public final class AnthropicLlmService implements LlmService {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Block(String type, String text) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Usage(@JsonProperty("input_tokens") Integer inputTokens, @JsonProperty("output_tokens") Integer outputTokens) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(List<Block> content, Usage usage) {}

    private final RestClient client;
    private final String model;
    private final int maxOutputTokens;

    public AnthropicLlmService(RestClient client, String model, int maxOutputTokens) {
        this.client = client;
        this.model = model;
        this.maxOutputTokens = maxOutputTokens;
    }

    private Map<String, Object> body(String systemPrompt, List<ChatMessage> messages, boolean stream) {
        List<Map<String, String>> wire = new ArrayList<>();
        for (ChatMessage m : messages) {
            wire.add(Map.of("role", m.role(), "content", m.content()));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_tokens", maxOutputTokens);
        body.put("system", systemPrompt);
        body.put("messages", wire);
        if (stream) {
            body.put("stream", true);
        }
        return body;
    }

    @Override
    public ChatResult streamChat(String systemPrompt, List<ChatMessage> messages, TokenSink sink) {
        try {
            StreamOutcome o = client.post().uri("/v1/messages").body(body(systemPrompt, messages, true)).exchange((req, res) -> {
                if (res.getStatusCode().isError()) {
                    int s = res.getStatusCode().value();
                    throw new LlmException(s == 429 || s == 529 || s >= 500, "Model request failed (HTTP " + s + ").");
                }
                try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(res.getBody(), java.nio.charset.StandardCharsets.UTF_8))) {
                    return StreamParsers.anthropic(in, sink);
                }
            });
            return new ChatResult(o.text(), o.inputTokens(), o.outputTokens(), "anthropic:" + model);
        } catch (ResourceAccessException e) {
            throw new LlmException(true, "The model provider is not reachable.");
        }
    }

    @Override
    public ChatResult chat(String systemPrompt, List<ChatMessage> messages) {
        Map<String, Object> body = body(systemPrompt, messages, false);
        try {
            Response r = client.post().uri("/v1/messages").body(body).retrieve().body(Response.class);
            if (r == null || r.content() == null) {
                throw new LlmException(false, "The model provider returned an empty response.");
            }
            StringBuilder text = new StringBuilder();
            for (Block b : r.content()) {
                if ("text".equals(b.type()) && b.text() != null) {
                    text.append(b.text());
                }
            }
            Usage u = r.usage();
            return new ChatResult(text.toString(),
                    u == null || u.inputTokens() == null ? 0 : u.inputTokens(),
                    u == null || u.outputTokens() == null ? 0 : u.outputTokens(), "anthropic:" + model);
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            throw new LlmException(s == 429 || s == 529 || s >= 500, "Model request failed (HTTP " + s + ").");
        } catch (ResourceAccessException e) {
            throw new LlmException(true, "The model provider is not reachable.");
        }
    }
}
