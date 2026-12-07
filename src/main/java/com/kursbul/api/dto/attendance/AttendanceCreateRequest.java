package com.kursbul.api.dto.attendance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/**
 * Create a yoklama. {@code heldAt} is an instant (ISO 8601 with Z or an offset); the seconds are kept, a fraction is cut. Students of the
 * roster that are left out of {@code entries} are saved as absent. {@code entries} may be empty or left out (everybody absent).
 */
public record AttendanceCreateRequest(
        @NotNull Instant heldAt,
        @Size(max = 1000) List<@Valid @NotNull AttendanceEntryRequest> entries) {
}
