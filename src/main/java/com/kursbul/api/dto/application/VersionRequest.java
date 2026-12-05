package com.kursbul.api.dto.application;

/** The version the provider read: review and accept. A missing one is 400 VERSION_REQUIRED, an old one 409 STALE_VERSION. */
public record VersionRequest(Integer version) {
}
