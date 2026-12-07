package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.Instant;
import java.util.UUID;

/** A row of the admin course list (admin panel 3.5): every status, held and hidden courses included. */
public record AdminCourseItem(UUID id, String name, UUID providerId, String providerName, CourseType type, CourseStatus status, boolean onAdminHold,
                              boolean acceptingApplications, boolean publiclyVisible, Instant updatedAt) {
}
