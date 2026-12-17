package com.codelens.repo;

public record FileContentResponse(String path, String language, long sizeBytes, int lineCount, String content) {}
