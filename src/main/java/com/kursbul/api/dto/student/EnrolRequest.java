package com.kursbul.api.dto.student;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;

/** {@code POST /students/{studentId}/enrolments}: the course, the start date (default today) and the first dues period (optional, for step M4). */
public record EnrolRequest(@NotNull UUID courseId, LocalDate startDate, LocalDate firstDuesPeriodStart) {
}
