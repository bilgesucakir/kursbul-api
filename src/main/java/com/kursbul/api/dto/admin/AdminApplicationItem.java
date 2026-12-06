package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the admin application list (admin panel 3.6). No email, phone, birth date or health data. {@code courseId}, {@code providerId}
 * and {@code courseType} are null when the course is gone; the names are the snapshots taken when the application was sent.
 */
public record AdminApplicationItem(UUID id, ApplicationStatus status, UUID courseId, CourseType courseType, String courseName,
                                   UUID providerId, String providerName, UUID accountId, String applicantFirstName,
                                   String applicantLastName, Instant submittedAt, Instant updatedAt) {
}
