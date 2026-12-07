package com.kursbul.api.dto.student;

import com.kursbul.api.entity.student.enums.StudentSource;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A student in a course. {@code open} = no end date. {@code applicationId} is set for enrolments that came from an application. */
public record EnrolmentResponse(UUID id, UUID courseId, String courseName, LocalDate startDate, LocalDate endDate, boolean open,
                                StudentSource source, UUID applicationId, LocalDate firstDuesPeriodStart, Instant createdAt) {
}
