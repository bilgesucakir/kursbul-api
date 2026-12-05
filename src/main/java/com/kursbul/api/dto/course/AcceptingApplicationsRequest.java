package com.kursbul.api.dto.course;

import jakarta.validation.constraints.NotNull;

/** Switch "accepting applications" on or off by hand (doc 02). {@code version} is the course version the caller read. */
public record AcceptingApplicationsRequest(@NotNull Boolean accepting, Integer version) {
}
