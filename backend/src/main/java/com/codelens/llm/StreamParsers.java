package com.codelens.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;

/**
 * Parsers for the three providers' streaming wire formats. They only read lines and call the sink, so
 * they are testable with a StringReader. Formats are written from memory of the public docs and are
 * unverified against the live services.
 */
final class StreamParsers {

    private static final ObjectMapper JSON = new ObjectMapper();

    private StreamParsers() {}

    /** Ollama: one JSON object per line; the last has "done": true plus token counts. */
    static StreamOutcome ollama(BufferedReader in, TokenSink sink) throws IOException {
        StringBuilder text = new StringBuilder();
        int inTokens = 0;
        int outTokens = 0;
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode n = parse(line);
            if (n.hasNonNull("error")) {
                throw new LlmException(false, "Ollama reported an error while generating.");
            }
            String token = n.path("message").path("content").asText("");
            if (!token.isEmpty()) {
                text.append(token);
                if (!sink.accept(token)) {
                    return new StreamOutcome(text.toString(), inTokens, outTokens, true);
                }
            }
            if (n.path("done").asBoolean(false)) {
                inTokens = n.path("prompt_eval_count").asInt(0);
                outTokens = n.path("eval_count").asInt(0);
                break;
            }
        }
        return new StreamOutcome(text.toString(), inTokens, outTokens, false);
    }

    /** OpenAI-compatible: "data: {json}" lines ending with "data: [DONE]"; usage arrives in a final chunk if requested. */
    static StreamOutcome openAi(BufferedReader in, TokenSink sink) throws IOException {
        StringBuilder text = new StringBuilder();
        int inTokens = 0;
        int outTokens = 0;
        String line;
        while ((line = in.readLine()) != null) {
            String data = dataOf(line);
            if (data == null) {
                continue;
            }
            if (data.equals("[DONE]")) {
                break;
            }
            JsonNode n = parse(data);
            if (n.hasNonNull("error")) {
                throw new LlmException(false, "The model provider reported an error while generating.");
            }
            JsonNode usage = n.path("usage");
            if (usage.isObject()) {
                inTokens = usage.path("prompt_tokens").asInt(inTokens);
                outTokens = usage.path("completion_tokens").asInt(outTokens);
            }
            String token = n.path("choices").path(0).path("delta").path("content").asText("");
            if (!token.isEmpty()) {
                text.append(token);
                if (!sink.accept(token)) {
                    return new StreamOutcome(text.toString(), inTokens, outTokens, true);
                }
            }
        }
        return new StreamOutcome(text.toString(), inTokens, outTokens, false);
    }

    /** Anthropic: "data: {json}" lines whose "type" is message_start, content_block_delta, message_delta, error, ... */
    static StreamOutcome anthropic(BufferedReader in, TokenSink sink) throws IOException {
        StringBuilder text = new StringBuilder();
        int inTokens = 0;
        int outTokens = 0;
        String line;
        while ((line = in.readLine()) != null) {
            String data = dataOf(line);
            if (data == null) {
                continue;
            }
            JsonNode n = parse(data);
            switch (n.path("type").asText("")) {
                case "message_start" -> inTokens = n.path("message").path("usage").path("input_tokens").asInt(inTokens);
                case "message_delta" -> outTokens = n.path("usage").path("output_tokens").asInt(outTokens);
                case "error" -> throw new LlmException(false, "The model provider reported an error while generating.");
                case "content_block_delta" -> {
                    JsonNode delta = n.path("delta");
                    if ("text_delta".equals(delta.path("type").asText(""))) {
                        String token = delta.path("text").asText("");
                        if (!token.isEmpty()) {
                            text.append(token);
                            if (!sink.accept(token)) {
                                return new StreamOutcome(text.toString(), inTokens, outTokens, true);
                            }
                        }
                    }
                }
                default -> {
                    // ping, content_block_start/stop, message_stop: nothing to do
                }
            }
        }
        return new StreamOutcome(text.toString(), inTokens, outTokens, false);
    }

    private static String dataOf(String line) {
        if (!line.startsWith("data:")) {
            return null;
        }
        String d = line.substring(5).strip();
        return d.isEmpty() ? null : d;
    }

    private static JsonNode parse(String json) {
        try {
            return JSON.readTree(json);
        } catch (IOException e) {
            throw new LlmException(false, "The model provider sent a malformed streaming response.");
        }
    }
}
