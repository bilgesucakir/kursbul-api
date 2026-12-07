package com.kursbul.api.dto.attendance;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** One student of a yoklama: came or not, and an optional note (up to 500 characters, mainly for absent students). */
public record AttendanceEntryRequest(
        @NotNull UUID studentId,
        @NotNull Boolean present,
        @Size(max = 500) String note) {
}
