package com.codelens.llm;

import com.codelens.common.config.CodeLensProperties;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Chooses the embedding provider from codelens.embedding.provider = ollama (default) | openai | fake. */
@Configuration
public class EmbeddingConfig {

    @Bean
    @ConditionalOnProperty(prefix = "codelens.embedding", name = "provider", havingValue = "fake")
    EmbeddingService fakeEmbeddingService(CodeLensProperties props) {
        return new FakeEmbeddingService(props.embedding().dimensions());
    }

    @Bean
    @ConditionalOnProperty(prefix = "codelens.embedding", name = "provider", havingValue = "ollama", matchIfMissing = true)
    EmbeddingService ollamaEmbeddingService(CodeLensProperties props, RestClient.Builder builder) {
        CodeLensProperties.Embedding e = props.embedding();
        String baseUrl = e.baseUrl().isBlank() ? "http://localhost:11434" : e.baseUrl();
        RestClient client = builder.baseUrl(baseUrl).requestFactory(factory(e.timeoutSeconds())).build();
        return new OllamaEmbeddingService(client, e.model(), e.dimensions());
    }

    @Bean
    @ConditionalOnProperty(prefix = "codelens.embedding", name = "provider", havingValue = "openai")
    EmbeddingService openAiEmbeddingService(CodeLensProperties props, RestClient.Builder builder) {
        CodeLensProperties.Embedding e = props.embedding();
        if (e.apiKey().isBlank()) {
            throw new IllegalStateException("codelens.embedding.api-key (OPENAI_API_KEY) is required for provider=openai");
        }
        String baseUrl = e.baseUrl().isBlank() ? "https://api.openai.com" : e.baseUrl();
        RestClient client = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + e.apiKey())
                .requestFactory(factory(e.timeoutSeconds()))
                .build();
        return new OpenAiEmbeddingService(client, e.model(), e.dimensions());
    }

    @Bean
    EmbeddingBatcher embeddingBatcher(EmbeddingService service, CodeLensProperties props) {
        return new EmbeddingBatcher(service, props.embedding().batchSize(), props.embedding().maxRetries());
    }

    private static SimpleClientHttpRequestFactory factory(int timeoutSeconds) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout((int) Duration.ofSeconds(10).toMillis());
        f.setReadTimeout((int) Duration.ofSeconds(timeoutSeconds).toMillis());
        return f;
    }
}
