package com.kursbul.api.util.attendance;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.Text;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;

/** Pure rules of the yoklama (doc 32): the time of a yoklama, the Turkish day, the name order. */
public final class AttendanceRules {

    public static final ZoneId ZONE = StatsDays.ZONE;
    public static final LocalDate EARLIEST_DAY = LocalDate.of(2000, 1, 1);
    /** A yoklama may be dated at most this far ahead (a lesson later today or tomorrow, a clock that is a bit off). */
    public static final Duration MAX_AHEAD = Duration.ofDays(1);
    /** The longest export range in days, both ends included. */
    public static final int MAX_EXPORT_DAYS = 366;

    private AttendanceRules() {
    }

    /** The second the yoklama is kept to: the fraction is cut. */
    public static Instant toSecond(Instant at) {
        return at.truncatedTo(ChronoUnit.SECONDS);
    }

    /** Checks a time picked by the kurum and returns it cut to the second; 400 {@code ATTENDANCE_TIME_INVALID}. */
    public static Instant checkHeldAt(Instant heldAt, Clock clock) {
        Instant at = toSecond(heldAt);
        if (at.isBefore(EARLIEST_DAY.atStartOfDay(ZONE).toInstant()) || at.isAfter(clock.instant().plus(MAX_AHEAD))) {
            throw bad("ATTENDANCE_TIME_INVALID", "The date and time of the yoklama must be after 2000 and at most one day ahead.");
        }
        return at;
    }

    /** The calendar day in Turkey of an instant. */
    public static LocalDate dayOf(Instant at) {
        return at.atZone(ZONE).toLocalDate();
    }

    public static Instant startOfDay(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    /** The note as stored: trimmed, blank = none. */
    public static String note(String note) {
        return Text.trimToNull(note);
    }

    public static String fullName(StudentEntity s) {
        return s.getFirstName() + " " + s.getLastName();
    }

    /** The name of a manager account, or null when the account is gone. */
    public static String personName(AccountEntity a) {
        return a == null ? null : a.getFirstName() + " " + a.getLastName();
    }

    /** First name, then last name, Turkish letters folded, then the exact letters and the id (a stable order). */
    public static final Comparator<StudentEntity> BY_NAME = Comparator
            .comparing((StudentEntity s) -> Text.fold(s.getFirstName()))
            .thenComparing(s -> Text.fold(s.getLastName()))
            .thenComparing(StudentEntity::getFirstName)
            .thenComparing(StudentEntity::getLastName)
            .thenComparing(StudentEntity::getId);

    public static ApiException exportRange(String message) {
        return bad("EXPORT_RANGE_INVALID", message);
    }
}
