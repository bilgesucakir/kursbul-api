package com.kursbul.api.dto.coursejoin;

import java.time.Instant;

/** The join code of a course. {@code usable} = enabled and not past its end date (the course is not archived: an archived course has no code). */
public record JoinCodeResponse(String code, Instant expiresAt, boolean enabled, boolean usable, Instant createdAt, Instant updatedAt) {
}
