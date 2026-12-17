package com.codelens.llm;

public record ChatResult(String text, int inputTokens, int outputTokens, String model) {}
