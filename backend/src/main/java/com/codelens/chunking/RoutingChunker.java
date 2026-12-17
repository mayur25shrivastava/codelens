package com.codelens.chunking;

import java.util.List;

/** Uses the Java AST chunker for Java files and the line chunker for everything else. */
public final class RoutingChunker implements Chunker {

    private final Chunker java;
    private final Chunker lines;

    public RoutingChunker(Chunker java, Chunker lines) {
        this.java = java;
        this.lines = lines;
    }

    /** Changes when either chunker changes, so the incremental re-index check forces a rebuild. */
    @Override
    public String version() {
        return java.version() + "+" + lines.version();
    }

    @Override
    public List<CodeChunk> chunk(String path, String language, String content) {
        return "java".equals(language) ? java.chunk(path, language, content) : lines.chunk(path, language, content);
    }
}
