package com.codelens.llm;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** OpenAI-compatible embeddings via POST /v1/embeddings with a requested output dimension. */
public final class OpenAiEmbeddingService implements EmbeddingService {

    record Item(int index, List<Float> embedding) {}

    record EmbedResponse(List<Item> data) {}

    private final RestClient client;
    private final String model;
    private final int dimensions;

    /** The client must already carry the Authorization header and base URL. */
    public OpenAiEmbeddingService(RestClient client, String model, int dimensions) {
        this.client = client;
        this.model = model;
        this.dimensions = dimensions;
    }

    @Override
    public String modelName() {
        return "openai:" + model + ":" + dimensions;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", texts);
        body.put("dimensions", dimensions);
        try {
            EmbedResponse resp = client.post().uri("/v1/embeddings").body(body).retrieve().body(EmbedResponse.class);
            if (resp == null || resp.data() == null) {
                throw new EmbeddingProviderException(false, "Embedding provider returned an empty response.");
            }
            return resp.data().stream()
                    .sorted(Comparator.comparingInt(Item::index))
                    .map(i -> OllamaEmbeddingService.toArray(i.embedding()))
                    .toList();
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            throw new EmbeddingProviderException(s == 429 || s >= 500, "Embedding request failed (HTTP " + s + ").");
        } catch (ResourceAccessException e) {
            throw new EmbeddingProviderException(true, "Embedding provider is not reachable.");
        }
    }
}
