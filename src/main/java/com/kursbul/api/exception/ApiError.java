package com.kursbul.api.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The one JSON error body of the API: {@code {"code": "...", "message": "..."}}, plus an optional {@code details} object for the few errors that
 * give the client something to act on (the existing equipment item of a duplicate name, the fresh summary of an import whose stock changed). Absent
 * when there is none. Never contains user input or secrets.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(String code, String message, Object details) {

    public ApiError(String code, String message) {
        this(code, message, null);
    }
}
