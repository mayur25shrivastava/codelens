package com.codelens.common.error;

/**
 * Base for application errors that map to the standard error body (docs/API_SPEC.md).
 * Holds a plain int status so domain code stays free of Spring types.
 */
public class CodeLensException extends RuntimeException {

    private final int httpStatus;
    private final String code;

    public CodeLensException(int httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }
}
