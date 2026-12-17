package com.codelens.chunking;

import java.util.List;

/** Splits one file into chunks. Implementations: LineChunker (Phase 2), JavaAstChunker (Phase 6). */
public interface Chunker {

    /** Stored with each chunk so re-indexing can detect chunker upgrades. */
    String version();

    List<CodeChunk> chunk(String path, String language, String content);
}
