package com.kursbul.api.dto.student;

import java.time.LocalDate;

/** {@code POST .../enrolments/{enrolmentId}/end}: the end date (default today; not before the start, not in the future). The body may be left out. */
public record EndEnrolmentRequest(LocalDate endDate) {
}
