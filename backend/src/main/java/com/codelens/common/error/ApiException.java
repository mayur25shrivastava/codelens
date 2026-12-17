package com.codelens.common.error;

import org.springframework.http.HttpStatus;

/** Convenience subclass taking a Spring HttpStatus. */
public class ApiException extends CodeLensException {

    public ApiException(HttpStatus status, String code, String message) {
        super(status.value(), code, message);
    }
}
