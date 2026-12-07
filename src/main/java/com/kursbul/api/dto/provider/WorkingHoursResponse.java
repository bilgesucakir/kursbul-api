package com.kursbul.api.dto.provider;

import java.time.DayOfWeek;
import java.util.List;

/** Structured working hours (doc 15, doc 18): always exactly 7 days, Monday to Sunday. Times are {@code HH:mm}, null on a closed day. */
public record WorkingHoursResponse(List<Day> days, boolean publicHolidaysClosed) {

    public record Day(DayOfWeek day, boolean open, String opensAt, String closesAt) {
    }
}
