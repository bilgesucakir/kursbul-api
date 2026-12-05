package com.kursbul.api.dto.coursespace;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/**
 * An announcement. The author's account is never shown.
 *
 * @param readCount     provider side only (absent for members): how many current members read it. Only a number, never who
 * @param audienceCount provider side only: how many accounts are accepted members of the course now
 */
public record AnnouncementResponse(UUID id, UUID courseId, String title, String body, boolean pinned, Instant createdAt, Instant updatedAt,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) Integer readCount,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) Integer audienceCount) {
}
