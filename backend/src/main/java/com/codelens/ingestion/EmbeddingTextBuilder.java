package com.codelens.ingestion;

import com.codelens.chunking.CodeChunk;

/** Builds the text that is embedded: a small header (path, language, symbol, signature) followed by the code. */
public final class EmbeddingTextBuilder {

    private EmbeddingTextBuilder() {}

    public static String build(String path, String language, CodeChunk chunk) {
        return build(path, language, chunk, true);
    }

    /** {@code header=false} embeds the bare code; used by the Phase 9 eval to measure what the header contributes. */
    public static String build(String path, String language, CodeChunk chunk, boolean header) {
        if (!header) {
            return chunk.content();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(path).append('\n');
        sb.append("Language: ").append(language).append('\n');
        if (chunk.symbolName() != null) {
            sb.append("Symbol: ").append(chunk.symbolName());
            if (chunk.symbolType() != null) {
                sb.append(" (").append(chunk.symbolType()).append(')');
            }
            sb.append('\n');
        }
        if (chunk.signature() != null && !chunk.signature().isBlank()) {
            sb.append("Signature: ").append(chunk.signature()).append('\n');
        }
        sb.append("---\n").append(chunk.content());
        return sb.toString();
    }
}
