package com.codelens.common.error;

import java.time.Instant;
import java.util.List;

/** Standard error body, see docs/API_SPEC.md. */
public record ErrorResponse(
        Instant timestamp, int status, String code, String message, String requestId, List<Detail> details) {

    public record Detail(String field, String issue) {}
}
