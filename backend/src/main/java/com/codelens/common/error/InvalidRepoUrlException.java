package com.codelens.common.error;

public class InvalidRepoUrlException extends CodeLensException {
    public InvalidRepoUrlException(String message) {
        super(422, "INVALID_REPO_URL", message);
    }
}
