package com.kursbul.api.dto.chat;

import com.kursbul.api.entity.application.enums.ApplicationStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * The snapshot inside a step line (doc 21, "Application steps in the thread"): the status that was reached and the course at that time.
 * {@code tryoutAt} and {@code tryoutPlace} are set only for TRYOUT_PENDING. Never the tryout notes, never anything of the application form.
 * {@code applicationId} and {@code courseId} are null once the application or the course is gone.
 */
public record MessageEventResponse(UUID applicationId, ApplicationStatus status, UUID courseId, String courseName, Instant tryoutAt, String tryoutPlace) {
}
