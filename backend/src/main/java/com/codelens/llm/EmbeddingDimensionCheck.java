package com.codelens.llm;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Fails startup if the configured embedding dimension differs from the vector(N) column (docs/DATA_MODEL.md). */
@Component
public class EmbeddingDimensionCheck implements ApplicationRunner {

    private final JdbcClient jdbc;
    private final EmbeddingService embeddings;

    public EmbeddingDimensionCheck(JdbcClient jdbc, EmbeddingService embeddings) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
    }

    @Override
    public void run(ApplicationArguments args) {
        // For pgvector's vector type, atttypmod holds the declared dimension.
        Integer columnDims = jdbc.sql("select atttypmod from pg_attribute "
                        + "where attrelid = 'chunks'::regclass and attname = 'embedding'")
                .query(Integer.class)
                .single();
        if (columnDims == null || columnDims != embeddings.dimensions()) {
            throw new IllegalStateException("Embedding dimension mismatch: chunks.embedding is vector(" + columnDims
                    + ") but codelens.embedding.dimensions is " + embeddings.dimensions()
                    + ". See the re-embed procedure in docs/DATA_MODEL.md.");
        }
    }
}
