package com.kursbul.api.dto.attendance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/**
 * Correct a yoklama: the same fields as the create plus the {@code version} that was read (409 {@code STALE_VERSION} when it moved). A full
 * replace of the entries: students on the roster of the (new) date that are left out are saved as absent; students that are in the yoklama
 * now and are not listed and not on that roster are removed.
 */
public record AttendanceUpdateRequest(
        @NotNull Integer version,
        @NotNull Instant heldAt,
        @Size(max = 1000) List<@Valid @NotNull AttendanceEntryRequest> entries) {
}
