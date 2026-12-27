package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** The payment dates of a ONE_TIME course (doc 33 section 18): first and last day, both included, start not after end. */
public record DuesWindowRequest(@NotNull LocalDate startDate, @NotNull LocalDate endDate) {
}
