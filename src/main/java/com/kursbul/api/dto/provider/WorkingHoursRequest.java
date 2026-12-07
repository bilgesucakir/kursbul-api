package com.kursbul.api.dto.provider;

import java.time.DayOfWeek;
import java.util.List;

/**
 * Structured working hours in a provider request (doc 15). All 7 days, each once, and the public holiday flag are checked by
 * {@code WorkingHoursRules} (400 {@code WORKING_HOURS_INVALID}). Times are {@code HH:mm}, 24 hours.
 */
public record WorkingHoursRequest(List<Day> days, Boolean publicHolidaysClosed) {

    /** {@code open} true needs both times (closesAt after opensAt); false takes none. */
    public record Day(DayOfWeek day, Boolean open, String opensAt, String closesAt) {
    }
}
