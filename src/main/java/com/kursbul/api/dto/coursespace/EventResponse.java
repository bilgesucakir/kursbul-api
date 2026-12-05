package com.kursbul.api.dto.coursespace;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/**
 * An event of a course space, with the course it belongs to (the combined "Upcoming events" list needs the name).
 *
 * @param readCount     provider side only (absent for members): how many current members read it. Only a number, never who
 * @param audienceCount provider side only: how many accounts are accepted members of the course now
 */
public record EventResponse(UUID id, UUID courseId, String courseName, String title, Instant startsAt, Instant endsAt, String place,
                            String description, String linkUrl, Instant createdAt, Instant updatedAt,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Integer readCount,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Integer audienceCount) {
}
