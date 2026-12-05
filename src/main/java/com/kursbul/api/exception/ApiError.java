package com.kursbul.api.exception;

/** The one JSON error body of the API: {@code {"code": "...", "message": "..."}}. Never contains user input or secrets. */
public record ApiError(String code, String message) {
}
