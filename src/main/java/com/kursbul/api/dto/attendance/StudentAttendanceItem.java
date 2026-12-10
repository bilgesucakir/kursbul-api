package com.kursbul.api.dto.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/** One mark of one student in one yoklama (the student attendance list): which yoklama and course, when (UTC and Turkish clock), present or not, the kurum's note. */
public record StudentAttendanceItem(UUID sessionId, UUID courseId, String courseName, Instant heldAt, LocalDate heldDate, LocalTime heldTime,
                                    boolean present, String note) {
}
