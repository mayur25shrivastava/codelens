package com.codelens.llm;

import com.codelens.common.error.CodeLensException;

public class LlmException extends CodeLensException {

    private final boolean retryable;

    public LlmException(boolean retryable, String message) {
        super(502, "PROVIDER_UNAVAILABLE", message);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
