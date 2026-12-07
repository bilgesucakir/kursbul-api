package com.kursbul.api.dto.attendance;

import java.util.UUID;

public record AttendanceEntryResponse(UUID studentId, String firstName, String lastName, boolean passive, boolean present, String note) {
}
