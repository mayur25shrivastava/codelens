package com.codelens.eval;

/** One chunk the retriever put into the final context: file path and 1-based inclusive line range. */
public record Retrieved(String path, int startLine, int endLine) {}
