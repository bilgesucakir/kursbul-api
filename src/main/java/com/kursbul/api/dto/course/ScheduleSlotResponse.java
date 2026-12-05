package com.kursbul.api.dto.course;

import java.time.LocalTime;

/** One weekly meeting of a course. */
public record ScheduleSlotResponse(int dayOfWeek, LocalTime startTime, LocalTime endTime) {
}
