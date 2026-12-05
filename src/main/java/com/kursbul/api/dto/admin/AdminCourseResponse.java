package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.course.enums.CourseStatus;
import java.util.UUID;

/** The answer of the course moderation actions: the course, its status and whether the admin hold is set. */
public record AdminCourseResponse(UUID id, UUID providerId, String name, CourseStatus status, boolean onAdminHold) {
}
