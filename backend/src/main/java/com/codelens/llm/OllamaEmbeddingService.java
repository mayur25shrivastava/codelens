package com.codelens.llm;

import java.util.List;
import java.util.Map;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Local Ollama embeddings via POST /api/embed (batch input). Verify model/dimension in Ollama docs before use. */
public final class OllamaEmbeddingService implements EmbeddingService {

    record EmbedResponse(List<List<Float>> embeddings) {}

    private final RestClient client;
    private final String model;
    private final int dimensions;

    public OllamaEmbeddingService(RestClient client, String model, int dimensions) {
        this.client = client;
        this.model = model;
        this.dimensions = dimensions;
    }

    @Override
    public String modelName() {
        return "ollama:" + model;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        try {
            EmbedResponse resp = client.post()
                    .uri("/api/embed")
                    .body(Map.of("model", model, "input", texts))
                    .retrieve()
                    .body(EmbedResponse.class);
            if (resp == null || resp.embeddings() == null) {
                throw new EmbeddingProviderException(false, "Ollama returned an empty response.");
            }
            return resp.embeddings().stream().map(OllamaEmbeddingService::toArray).toList();
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            throw new EmbeddingProviderException(s == 429 || s >= 500, "Ollama embedding request failed (HTTP " + s + ").");
        } catch (ResourceAccessException e) {
            throw new EmbeddingProviderException(true, "Ollama is not reachable at the configured base URL.");
        }
    }

    static float[] toArray(List<Float> list) {
        float[] a = new float[list.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = list.get(i);
        }
        return a;
    }
}
