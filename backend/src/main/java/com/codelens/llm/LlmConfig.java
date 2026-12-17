package com.codelens.llm;

import com.codelens.common.config.CodeLensProperties;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Chooses the chat provider from codelens.llm.provider = ollama (default) | openai | anthropic | fake. */
@Configuration
public class LlmConfig {

    @Bean
    @ConditionalOnProperty(prefix = "codelens.llm", name = "provider", havingValue = "fake")
    LlmService fakeLlm(@org.springframework.beans.factory.annotation.Value("${codelens.llm.fake-delay-ms:0}") long delayMs) {
        return new FakeLlmService(delayMs);
    }

    @Bean
    @ConditionalOnProperty(prefix = "codelens.llm", name = "provider", havingValue = "ollama", matchIfMissing = true)
    LlmService ollamaLlm(CodeLensProperties props, RestClient.Builder builder) {
        CodeLensProperties.Llm l = props.llm();
        String baseUrl = l.baseUrl().isBlank() ? "http://localhost:11434" : l.baseUrl();
        RestClient client = builder.baseUrl(baseUrl).requestFactory(factory(l.timeoutSeconds())).build();
        return retrying(new OllamaLlmService(client, l.model(), l.maxOutputTokens()), l);
    }

    @Bean
    @ConditionalOnProperty(prefix = "codelens.llm", name = "provider", havingValue = "openai")
    LlmService openAiLlm(CodeLensProperties props, RestClient.Builder builder) {
        CodeLensProperties.Llm l = props.llm();
        requireKey(l);
        String baseUrl = l.baseUrl().isBlank() ? "https://api.openai.com" : l.baseUrl();
        RestClient client = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + l.apiKey())
                .requestFactory(factory(l.timeoutSeconds()))
                .build();
        return retrying(new OpenAiLlmService(client, l.model(), l.maxOutputTokens()), l);
    }

    @Bean
    @ConditionalOnProperty(prefix = "codelens.llm", name = "provider", havingValue = "anthropic")
    LlmService anthropicLlm(CodeLensProperties props, RestClient.Builder builder) {
        CodeLensProperties.Llm l = props.llm();
        requireKey(l);
        String baseUrl = l.baseUrl().isBlank() ? "https://api.anthropic.com" : l.baseUrl();
        RestClient client = builder.baseUrl(baseUrl)
                .defaultHeader("x-api-key", l.apiKey())
                .defaultHeader("anthropic-version", "2023-06-01")
                .requestFactory(factory(l.timeoutSeconds()))
                .build();
        return retrying(new AnthropicLlmService(client, l.model(), l.maxOutputTokens()), l);
    }

    private static LlmService retrying(LlmService delegate, CodeLensProperties.Llm l) {
        return new RetryingLlmService(delegate, l.maxRetries());
    }

    private static void requireKey(CodeLensProperties.Llm l) {
        if (l.apiKey().isBlank()) {
            throw new IllegalStateException("codelens.llm.api-key (CODELENS_LLM_API_KEY) is required for provider=" + l.provider());
        }
    }

    private static SimpleClientHttpRequestFactory factory(int timeoutSeconds) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout((int) Duration.ofSeconds(10).toMillis());
        f.setReadTimeout((int) Duration.ofSeconds(timeoutSeconds).toMillis());
        return f;
    }
}
