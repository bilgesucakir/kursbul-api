package com.kursbul.api.dto.student;

import com.kursbul.api.entity.student.enums.StudentSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A student in a course. {@code open} = no end date. {@code applicationId} is set for enrolments that came from an application.
 * {@code personalAmount} is the student's own aidat amount (null = the course's regular price, doc 33).
 */
public record EnrolmentResponse(UUID id, UUID courseId, String courseName, LocalDate startDate, LocalDate endDate, boolean open,
                                StudentSource source, UUID applicationId, LocalDate firstDuesPeriodStart, BigDecimal personalAmount,
                                Instant createdAt) {
}
