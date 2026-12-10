package com.kursbul.api.dto.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * The yoklama that already holds the time (in the {@code details.existing} of the 409 {@code ATTENDANCE_ALREADY_EXISTS}), so the screen can open
 * it instead. {@code heldAt} is the UTC instant, {@code heldDate} and {@code heldTime} the same moment on the Turkish clock.
 */
public record AttendanceExistingSession(UUID id, Instant heldAt, LocalDate heldDate, LocalTime heldTime) {
}
