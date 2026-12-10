package com.kursbul.api.dto.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * A yoklama in the list. {@code heldAt} is the instant (UTC); {@code heldDate} and {@code heldTime} are the same moment on the Turkish
 * clock (Europe/Istanbul, seconds kept). {@code createdByName} / {@code updatedByName} are null when the account is gone. {@code studentPresent}
 * is only set when the list was filtered by {@code studentId}: whether that student was present in this yoklama (null otherwise).
 */
public record AttendanceSummaryResponse(UUID id, UUID courseId, Instant heldAt, LocalDate heldDate, LocalTime heldTime, int presentCount,
                                        int absentCount, String createdByName, String updatedByName, Instant createdAt, Instant updatedAt,
                                        Boolean studentPresent) {
}
