package com.kursbul.api.dto.stats;

import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;

/**
 * The period of a stats request: whole local days (Europe/Istanbul), both ends included. Default: the last 30 days up to
 * and including today. At most 400 days.
 */
public record StatsPeriod(LocalDate from, LocalDate to) {

    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 400;

    public static StatsPeriod resolve(LocalDate from, LocalDate to, Clock clock) {
        LocalDate end = to != null ? to : StatsDays.today(clock);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1);
        if (start.isAfter(end)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "The start date is after the end date.");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PERIOD_TOO_LONG", "A period can be at most " + MAX_DAYS + " days.");
        }
        return new StatsPeriod(start, end);
    }

    public int days() {
        return (int) ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** The period of the same length directly before this one. */
    public StatsPeriod previous() {
        return new StatsPeriod(from.minusDays(days()), from.minusDays(1));
    }

    /** First moment of the period. */
    public OffsetDateTime startAt() {
        return StatsDays.startOf(from);
    }

    /** First moment after the period (exclusive end). */
    public OffsetDateTime endAt() {
        return StatsDays.startOf(to.plusDays(1));
    }
}
