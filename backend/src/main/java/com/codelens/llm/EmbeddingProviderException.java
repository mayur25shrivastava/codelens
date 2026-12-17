package com.codelens.llm;

import com.codelens.common.error.CodeLensException;

public class EmbeddingProviderException extends CodeLensException {

    private final boolean retryable;

    public EmbeddingProviderException(boolean retryable, String message) {
        super(502, "PROVIDER_UNAVAILABLE", message);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
