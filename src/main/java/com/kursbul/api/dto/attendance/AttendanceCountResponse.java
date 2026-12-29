package com.kursbul.api.dto.attendance;

/** How many yoklamas a provider has over all its courses; 0 = nothing to download. */
public record AttendanceCountResponse(long sessions) {
}
