package com.kursbul.api.dto.student;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code PUT .../enrolments/{enrolmentId}}: the start date (required), the first dues period and the personal aidat amount (doc 33, Q-R). A full
 * replace of the editable fields: {@code null} clears the first dues period, and {@code null} removes the personal amount (the student follows the
 * course's regular price again). The personal amount is above 0, at most 1 000 000, with at most 2 decimals.
 */
public record EnrolmentUpdateRequest(
        @NotNull LocalDate startDate,
        LocalDate firstDuesPeriodStart,
        @DecimalMin("0.01") @DecimalMax("1000000.00") @Digits(integer = 7, fraction = 2) BigDecimal personalAmount) {
}
