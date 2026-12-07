package com.kursbul.api.dto.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** One yoklama with its entries (sorted by name) and the {@code version} to send back on a correction. */
public record AttendanceResponse(UUID id, UUID courseId, int version, Instant heldAt, LocalDate heldDate, LocalTime heldTime, int presentCount,
                                 int absentCount, String createdByName, String updatedByName, Instant createdAt, Instant updatedAt,
                                 List<AttendanceEntryResponse> entries) {
}
