package com.kursbul.api.dto.coursejoin;

import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One join as its own account sees it. {@code rejectReason} is shown on REJECTED. {@code expiresAt} (created + 30 days) is set while PENDING.
 * The student's details are those the user entered; nothing the kurum adds later is shown.
 */
public record CourseJoinResponse(UUID id, UUID courseId, String courseName, String providerName, CourseJoinStatus status,
                                 String studentFirstName, String studentLastName, LocalDate studentBirthDate,
                                 String rejectReason, Instant expiresAt, Instant createdAt, Instant decidedAt) {
}
