package com.kursbul.api.dto.student;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** {@code PUT .../enrolments/{enrolmentId}}: the start date (required) and the first dues period (null clears it). */
public record EnrolmentUpdateRequest(@NotNull LocalDate startDate, LocalDate firstDuesPeriodStart) {
}
