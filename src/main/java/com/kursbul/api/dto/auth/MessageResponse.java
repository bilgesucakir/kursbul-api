package com.kursbul.api.dto.auth;

/** A fixed, human-readable message for 202 answers. Same text whether or not the email exists. */
public record MessageResponse(String message) {
}
