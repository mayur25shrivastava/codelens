package com.codelens.llm;

/** What a streamed completion produced. Token counts are 0 when the provider did not report them. */
public record StreamOutcome(String text, int inputTokens, int outputTokens, boolean stoppedEarly) {}
