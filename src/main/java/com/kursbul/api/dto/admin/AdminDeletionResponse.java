package com.kursbul.api.dto.admin;

import java.util.Map;
import java.util.UUID;

/**
 * What an admin deletion removed (doc 23 section 6).
 *
 * @param targetType {@code ACCOUNT}, {@code PROVIDER} or {@code COURSE}
 * @param removed    counts of what went with it, for example {@code applications}, {@code courses}, {@code locations}; never names
 */
public record AdminDeletionResponse(UUID id, String targetType, Map<String, Long> removed) {
}
