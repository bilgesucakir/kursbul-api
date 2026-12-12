package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * The payment period of a MONTHLY course as days of the month (doc 33 section 17): {@code startDay} to {@code endDay}, both 1 to 31, start not after
 * end. A day past the last day of a month means that month's last day (30 in February is the 28th or 29th). Start equal to end is one reminder, on that day.
 */
public record DuesReminderRequest(@NotNull @Min(1) @Max(31) Integer startDay, @NotNull @Min(1) @Max(31) Integer endDay) {
}
