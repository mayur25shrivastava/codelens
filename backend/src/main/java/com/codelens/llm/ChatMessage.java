package com.codelens.llm;

/** role is "user" or "assistant"; the system prompt is passed separately. */
public record ChatMessage(String role, String content) {}
