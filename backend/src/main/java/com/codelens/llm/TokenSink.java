package com.codelens.llm;

/** Receives generated text as it arrives. */
@FunctionalInterface
public interface TokenSink {

    /** @return false to ask the provider adapter to stop generating (client went away or pressed Stop). */
    boolean accept(String token);
}
