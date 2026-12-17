package com.codelens.llm;

import java.util.List;

/** Our own embedding abstraction; provider adapters sit behind it (docs/TECH_DECISIONS.md ADR-003). */
public interface EmbeddingService {

    /** Identifies the model; stored on the repository so mixed-model data is detectable. */
    String modelName();

    /** Vector length this service produces. Must equal the vector(N) column. */
    int dimensions();

    /** Embeds the texts in one provider call. Output order matches input order. */
    List<float[]> embed(List<String> texts);
}
