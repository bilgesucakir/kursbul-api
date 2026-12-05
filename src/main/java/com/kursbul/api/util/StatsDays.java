package com.kursbul.api.util;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * The calendar day of the stats and tracking tables (course_daily_counter.day, demand_daily.day, stats periods) is a day
 * in Turkey, not in UTC: a family that searches at 01:00 local time counts for that local day.
 */
public final class StatsDays {

    public static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    private StatsDays() {
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(ZONE));
    }

    /** The first moment of the day (an {@code OffsetDateTime}, which the PostgreSQL driver binds as timestamptz). */
    public static OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(ZONE).toOffsetDateTime();
    }
}
