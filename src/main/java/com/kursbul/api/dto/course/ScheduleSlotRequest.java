package com.kursbul.api.dto.course;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;

/** One weekly meeting of a course: day 1 (Monday) to 7 (Sunday), times as {@code HH:mm}. End must be after start. */
public record ScheduleSlotRequest(
        @NotNull @Min(1) @Max(7) Integer dayOfWeek,
        @NotNull LocalTime startTime,
        @NotNull LocalTime endTime) {
}
