package com.kursbul.api.exception;

import org.springframework.http.HttpStatus;

/**
 * An expected, client-facing failure. The message is written by us and never contains user input,
 * passwords, tokens or codes.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Long retryAfterSeconds;
    private final transient Object details;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public ApiException(HttpStatus status, String code, String message, Long retryAfterSeconds) {
        this(status, code, message, retryAfterSeconds, null);
    }

    /** {@code details} (a DTO or a map) goes into the error body as {@code details}: only for errors the client can act on, never user input of others. */
    public ApiException(HttpStatus status, String code, String message, Long retryAfterSeconds, Object details) {
        // No stack trace: these are normal control flow, and a trace would only add noise to the logs.
        super(message, null, false, false);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
        this.details = details;
    }

    /** An error with a {@code details} object in its body. */
    public static ApiException withDetails(HttpStatus status, String code, String message, Object details) {
        return new ApiException(status, code, message, null, details);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    /** Seconds for the {@code Retry-After} header (429 / 503), or null. */
    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    /** Extra data for the error body, or null. */
    public Object getDetails() {
        return details;
    }
}
