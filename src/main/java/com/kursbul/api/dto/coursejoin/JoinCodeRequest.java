package com.kursbul.api.dto.coursejoin;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * Create the join code of a course or change it (doc 31). {@code expiresAt} is required (the kurum decides how long the code works; in the
 * future, at most {@code kursbul.course-joins.max-code-validity} ahead). {@code enabled} is optional: true when the code is created, unchanged
 * on an update.
 */
public record JoinCodeRequest(@NotNull Instant expiresAt, Boolean enabled) {
}
