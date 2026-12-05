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

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public ApiException(HttpStatus status, String code, String message, Long retryAfterSeconds) {
        // No stack trace: these are normal control flow, and a trace would only add noise to the logs.
        super(message, null, false, false);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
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
}
