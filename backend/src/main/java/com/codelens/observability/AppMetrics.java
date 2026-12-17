package com.codelens.observability;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * The few business metrics worth graphing, exposed on /actuator/prometheus. Tag values come from fixed sets
 * (outcomes, categories, configured model names), never from user input, so cardinality stays small.
 */
@Component
public class AppMetrics {

    private final MeterRegistry registry;

    public AppMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** outcome: answered | not_found | cancelled | failed */
    public void question(String outcome) {
        registry.counter("codelens.qa.questions", "outcome", outcome).increment();
    }

    public void retrieval(long nanos) {
        registry.timer("codelens.qa.retrieval").record(nanos, TimeUnit.NANOSECONDS);
    }

    public void generation(long nanos) {
        registry.timer("codelens.qa.generation").record(nanos, TimeUnit.NANOSECONDS);
    }

    public void tokens(String model, int input, int output) {
        registry.counter("codelens.llm.tokens", "type", "input", "model", model).increment(input);
        registry.counter("codelens.llm.tokens", "type", "output", "model", model).increment(output);
    }

    public void cost(String model, double usd) {
        if (usd > 0) {
            registry.counter("codelens.llm.cost.usd", "model", model).increment(usd);
        }
    }

    /** category: ask | write | read */
    public void rateLimited(String category) {
        registry.counter("codelens.ratelimit.rejected", "category", category).increment();
    }

    public void quotaExceeded(String kind) {
        registry.counter("codelens.quota.rejected", "kind", kind).increment();
    }

    /** status: succeeded | failed; mode: full | incremental | unknown */
    public void ingestionJob(String status, String mode) {
        registry.counter("codelens.ingestion.jobs", "status", status, "mode", mode).increment();
    }

    public void ingestionTime(long nanos) {
        registry.timer("codelens.ingestion.duration").record(nanos, TimeUnit.NANOSECONDS);
    }
}
