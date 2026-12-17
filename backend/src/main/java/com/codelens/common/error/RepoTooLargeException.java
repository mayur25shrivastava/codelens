package com.codelens.common.error;

public class RepoTooLargeException extends CodeLensException {
    public RepoTooLargeException(String message) {
        super(413, "REPO_TOO_LARGE", message);
    }
}
