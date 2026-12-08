package com.kursbul.api.dto.student;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;

/**
 * {@code POST /students/{studentId}/enrolments}: the course, the start date (default today) and the first dues period (optional, doc 33).
 * {@code keepDiscountedPrice = true} stores the course's discounted price (İndirim) as the student's personal aidat amount; the course must have
 * an active discount at that moment, else 409 {@code NO_ACTIVE_DISCOUNT} and nothing is saved.
 */
public record EnrolRequest(@NotNull UUID courseId, LocalDate startDate, LocalDate firstDuesPeriodStart, Boolean keepDiscountedPrice) {
}
