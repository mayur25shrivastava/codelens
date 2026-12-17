package com.codelens.common.error;

import com.codelens.common.web.RequestIdFilter;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(CodeLensException.class)
    ResponseEntity<ErrorResponse> handleApi(CodeLensException ex) {
        ResponseEntity<ErrorResponse> res = build(HttpStatus.valueOf(ex.httpStatus()), ex.code(), ex.getMessage(), List.of());
        if (ex instanceof RateLimitedException limited) {
            return ResponseEntity.status(res.getStatusCode())
                    .header(org.springframework.http.HttpHeaders.RETRY_AFTER, String.valueOf(limited.retryAfterSeconds()))
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(res.getBody());
        }
        return res;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> handleBodyValidation(MethodArgumentNotValidException ex) {
        List<ErrorResponse.Detail> details = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ErrorResponse.Detail(fe.getField(), String.valueOf(fe.getDefaultMessage())))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed.", details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ErrorResponse> handleConstraint(ConstraintViolationException ex) {
        List<ErrorResponse.Detail> details = ex.getConstraintViolations().stream()
                .map(v -> new ErrorResponse.Detail(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed.", details);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleUnreadable(HttpMessageNotReadableException ex) {
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Malformed request body.", List.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException ex) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Method not allowed.", List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found.", List.of());
    }

    /** A malformed path or query value such as /api/repos/not-a-uuid is the caller's mistake, not a server error. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Invalid value for '" + ex.getName() + "'.", List.of());
    }

    /** The client went away mid-stream (SSE). Nothing can be written back, so just note it quietly. */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    void handleClientGone(AsyncRequestNotUsableException ex) {
        log.debug("Client disconnected: {}", ex.getMessage());
    }

    /**
     * Last resort. Framework exceptions that already carry an HTTP status (415, 406, 400 for a missing
     * parameter, ...) keep that status; everything else is a logged 500 with a generic message, never a stack trace.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> handleAny(Exception ex) {
        if (ex instanceof org.springframework.web.ErrorResponse framework) {
            HttpStatus status = HttpStatus.valueOf(framework.getStatusCode().value());
            String code = switch (status) {
                case BAD_REQUEST -> "VALIDATION_FAILED";
                case NOT_FOUND -> "NOT_FOUND";
                case METHOD_NOT_ALLOWED -> "METHOD_NOT_ALLOWED";
                case NOT_ACCEPTABLE -> "NOT_ACCEPTABLE";
                case UNSUPPORTED_MEDIA_TYPE -> "UNSUPPORTED_MEDIA_TYPE";
                default -> status.is5xxServerError() ? "INTERNAL_ERROR" : "REQUEST_REJECTED";
            };
            return build(status, code, status.getReasonPhrase() + ".", List.of());
        }
        log.error("Unhandled exception", ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected server error.", List.of());
    }

    private ResponseEntity<ErrorResponse> build(
            HttpStatus status, String code, String message, List<ErrorResponse.Detail> details) {
        ErrorResponse body = new ErrorResponse(
                Instant.now(), status.value(), code, message, MDC.get(RequestIdFilter.MDC_KEY), details);
        return ResponseEntity.status(status).contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(body);
    }
}
