package com.kursbul.api.util.dues;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.course.CourseRules;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;

/**
 * Pure rules of the dues records (doc 33): the period keys, which enrolment covers a period, the pre-fill amount and the kept discounted price.
 *
 * <p>Period keys (the stored {@code period_start}), by the billing period of the course when the record is made:
 * <ul>
 *   <li>{@code MONTHLY}: the first day of the month; any date of the month is accepted and normalised.</li>
 *   <li>{@code YEARLY}: the first day of the month the 12 month period starts in (the period runs to the day before the same month a year
 *       later). The kurum picks the month; the default is the month of the enrolment's first dues period (else its start date).</li>
 *   <li>{@code PER_TERM}: the start date the kurum picks, kept as it is (with an optional label).</li>
 *   <li>{@code PER_SESSION}: the lesson date, kept as it is (one record per student, course and date).</li>
 *   <li>{@code ONE_TIME}: the fixed date {@link #ONE_TIME_START}; the API shows no period for it (one record per student and course).</li>
 * </ul>
 */
public final class DuesRules {

    public static final ZoneId ZONE = StatsDays.ZONE;
    public static final LocalDate EARLIEST_DAY = LocalDate.of(2000, 1, 1);
    /** The stored period start of a one-time record (it is also the earliest day). */
    public static final LocalDate ONE_TIME_START = EARLIEST_DAY;
    /** A period may start at most this many months ahead of today (paying in advance). */
    public static final int MAX_AHEAD_MONTHS = 24;
    /** The longest term. */
    public static final int MAX_TERM_MONTHS = 24;
    /** How far back a lesson without a record still counts as unpaid. */
    public static final int LESSON_MONTHS_BACK = 12;
    /** The most periods of one "multiple periods" request. */
    public static final int MAX_PERIODS = 36;
    /** The most students of one bulk request. */
    public static final int MAX_BULK = 200;
    /** The longest export and totals range in days, both ends included. */
    public static final int MAX_EXPORT_DAYS = 366;
    public static final int MAX_TOTALS_DAYS = 1830;
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000.00");

    private DuesRules() {
    }

    // ---------------------------------------------------------------- period keys

    /** The stored period start for a date the client sent. */
    public static LocalDate normalise(BillingPeriod billing, LocalDate date) {
        return switch (billing) {
            case MONTHLY, YEARLY -> date.withDayOfMonth(1);
            case PER_TERM, PER_SESSION -> date;
            case ONE_TIME -> ONE_TIME_START;
        };
    }

    /** The last day of a period (inclusive); null for a one-time record, the start itself for a term start or a lesson date. */
    public static LocalDate periodEnd(BillingPeriod billing, LocalDate start) {
        return switch (billing) {
            case MONTHLY -> start.with(TemporalAdjusters.lastDayOfMonth());
            case YEARLY -> start.plusMonths(12).minusDays(1);
            case PER_TERM, PER_SESSION -> start;
            case ONE_TIME -> null;
        };
    }

    /** The last day of the period of a record: of a term the stored one, when it is known. */
    public static LocalDate periodEnd(DuesPaymentEntity d) {
        return d.getPeriodEnd() != null ? d.getPeriodEnd() : periodEnd(d.getBillingPeriod(), d.getPeriodStart());
    }

    /**
     * The last day a client sent for a term, checked: not before its start and at most {@link #MAX_TERM_MONTHS} months long (400
     * {@code DUES_PERIOD_INVALID}). Null when nothing was sent and for every other billing period.
     */
    public static LocalDate termEnd(BillingPeriod billing, LocalDate start, LocalDate end) {
        if (billing != BillingPeriod.PER_TERM || end == null) {
            return null;
        }
        if (end.isBefore(start) || !end.isBefore(start.plusMonths(MAX_TERM_MONTHS))) {
            throw bad("DUES_PERIOD_INVALID", "A term must not end before it starts and must be at most " + MAX_TERM_MONTHS + " months long.");
        }
        return end;
    }

    /** 400 {@code DUES_PERIOD_INVALID} when the period is before 2000 or more than {@link #MAX_AHEAD_MONTHS} months ahead. Nothing to check for a one-time record. */
    public static void checkPeriod(BillingPeriod billing, LocalDate start, LocalDate today) {
        if (billing == BillingPeriod.ONE_TIME) {
            return;
        }
        if (start.isBefore(EARLIEST_DAY) || start.isAfter(today.plusMonths(MAX_AHEAD_MONTHS))) {
            throw bad("DUES_PERIOD_INVALID", "The period must be after 2000 and at most " + MAX_AHEAD_MONTHS + " months ahead.");
        }
    }

    /**
     * The range of stored {@code period_start} values that the records of "the period of {@code reference}" have: one value for a month, a term
     * start, a lesson date and a one-time record; for a yearly period the starts of the 12 month periods that contain the reference date.
     */
    public static LocalDate[] recordRange(BillingPeriod billing, LocalDate reference) {
        return switch (billing) {
            case MONTHLY -> new LocalDate[] {reference.withDayOfMonth(1), reference.withDayOfMonth(1)};
            case YEARLY -> new LocalDate[] {reference.withDayOfMonth(1).minusMonths(11), reference};
            case PER_TERM, PER_SESSION -> new LocalDate[] {reference, reference};
            case ONE_TIME -> new LocalDate[] {ONE_TIME_START, ONE_TIME_START};
        };
    }

    /** The first dues period of an enrolment as a date: the kurum's pick, else the start date. */
    public static LocalDate firstPeriodBase(CourseEnrolmentEntity e) {
        return e.getFirstDuesPeriodStart() != null ? e.getFirstDuesPeriodStart() : e.getStartDate();
    }

    /** The first and the last day of a period window; {@code end} null = no end (a one-time record). */
    public record Window(LocalDate start, LocalDate end) {
    }

    /**
     * The period of one enrolment that contains the reference date, or null when the reference is before the enrolment's first dues period (then
     * nothing is "not recorded" for it). Monthly: the month of the reference. Yearly: the 12 month period that starts at the enrolment's first
     * dues month (or start month) and contains the reference (a new one every 12 months). Term and session: the reference date itself. One-time:
     * no window, today decides (the caller passes today as the reference).
     */
    public static Window windowOf(BillingPeriod billing, LocalDate reference, CourseEnrolmentEntity e) {
        LocalDate base = firstPeriodBase(e);
        switch (billing) {
            case MONTHLY: {
                LocalDate start = reference.withDayOfMonth(1);
                return start.isBefore(base.withDayOfMonth(1)) ? null : new Window(start, periodEnd(billing, start));
            }
            case YEARLY: {
                LocalDate anchor = base.withDayOfMonth(1);
                if (reference.isBefore(anchor)) {
                    return null;
                }
                long months = ChronoUnit.MONTHS.between(YearMonth.from(anchor), YearMonth.from(reference));
                LocalDate start = anchor.plusMonths(months / 12 * 12);
                return new Window(start, periodEnd(billing, start));
            }
            case PER_TERM:
            case PER_SESSION:
                return reference.isBefore(base) ? null : new Window(reference, reference);
            default:
                return new Window(reference, reference);
        }
    }

    /** Does the enrolment overlap the window (start on or before its end, end date null or on or after its start)? */
    public static boolean overlaps(CourseEnrolmentEntity e, Window w) {
        boolean startsInTime = w.end() == null || !e.getStartDate().isAfter(w.end());
        boolean endsInTime = e.getEndDate() == null || !e.getEndDate().isBefore(w.start());
        return startsInTime && endsInTime;
    }

    /**
     * The window a record of {@code start} must fit into the enrolment: the whole period (month, 12 months), the term or lesson date;
     * for a one-time record any enrolment of the student in the course will do.
     */
    public static Window recordWindow(BillingPeriod billing, LocalDate start, LocalDate termEnd) {
        return billing == BillingPeriod.ONE_TIME ? new Window(EARLIEST_DAY, null) : new Window(start, termEnd != null ? termEnd : periodEnd(billing, start));
    }

    /** {@link #windowOf} for a term with a known end: null when the whole term is before the enrolment's first dues period. */
    public static Window windowOf(BillingPeriod billing, LocalDate reference, LocalDate termEnd, CourseEnrolmentEntity e) {
        if (termEnd == null) {
            return windowOf(billing, reference, e);
        }
        return termEnd.isBefore(firstPeriodBase(e)) ? null : new Window(reference, termEnd);
    }

    // ---------------------------------------------------------------- lessons (PER_SESSION)

    /** The key of one student in one course. */
    public record Seat(UUID courseId, UUID studentId) {
    }

    /**
     * The past lesson days of one enrolment without a record, oldest first (doc 33 section 8a): the days of the course's program from the latest of the
     * enrolment's start, its first dues period, the course's start and {@link #LESSON_MONTHS_BACK} months ago, up to yesterday, never after the end of
     * the enrolment or the course. The yoklama corrects the program: a day the student was marked absent is no lesson to pay, a day outside the
     * program the student was present on is one. Two lessons on one day are one record, so one day.
     *
     * @param marks the student's yoklama marks in this course by day (true: present in at least one lesson of the day)
     */
    public static List<LocalDate> unpaidLessons(CourseEnrolmentEntity e, Set<LocalDate> recorded, Map<LocalDate, Boolean> marks, LocalDate today) {
        CourseEntity c = e.getCourse();
        LocalDate from = latest(latest(e.getStartDate(), firstPeriodBase(e)), latest(c.getStartDate(), today.minusMonths(LESSON_MONTHS_BACK)));
        LocalDate to = earliest(earliest(today.minusDays(1), e.getEndDate()), c.getEndDate());
        Set<Integer> weekdays = c.getScheduleSlots().stream().map(s -> s.getDayOfWeek().intValue()).collect(Collectors.toSet());
        List<LocalDate> open = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            boolean lesson = marks.getOrDefault(day, weekdays.contains(day.getDayOfWeek().getValue()));
            if (lesson && !recorded.contains(day)) {
                open.add(day);
            }
        }
        return open;
    }

    private static LocalDate latest(LocalDate a, LocalDate b) {
        return a == null || b != null && b.isAfter(a) ? b : a;
    }

    private static LocalDate earliest(LocalDate a, LocalDate b) {
        return a == null || b != null && b.isBefore(a) ? b : a;
    }

    // ---------------------------------------------------------------- amounts

    /**
     * The last payment day the kurum set on the course: the last reminder day in the month of {@code periodStart} (MONTHLY, section 17) or the end of the
     * payment dates (ONE_TIME, section 18). Null when nothing is set and for every other billing period.
     */
    public static LocalDate dueDay(CourseEntity course, BillingPeriod billing, LocalDate periodStart) {
        if (billing == BillingPeriod.ONE_TIME) {
            return course.getDuesWindowEnd();
        }
        Short lastDay = course.getDuesReminderEndDay();
        if (billing != BillingPeriod.MONTHLY || lastDay == null || periodStart == null) {
            return null;
        }
        return periodStart.withDayOfMonth(Math.min(lastDay, periodStart.lengthOfMonth()));
    }

    /**
     * Paid late? After the last payment day the kurum set ({@link #dueDay}); without one after the period ended. A term has no known end and a one-time
     * fee without payment dates no period, so for those it is not known: null. Always by the setting of today.
     */
    public static Boolean paidLate(DuesPaymentEntity d) {
        BillingPeriod billing = d.getBillingPeriod();
        LocalDate due = dueDay(d.getCourse(), billing, d.getPeriodStart());
        if (due == null) {
            if (billing == BillingPeriod.ONE_TIME || billing == BillingPeriod.PER_TERM) {
                return null;
            }
            due = periodEnd(billing, d.getPeriodStart());
        }
        return d.getPaidOn().isAfter(due);
    }

    /** True for a course that has a dues period: not free and with a billing period and a price. */
    public static boolean hasDues(CourseEntity c) {
        return !Boolean.TRUE.equals(c.getFree()) && c.getBillingPeriod() != null && c.getPriceAmount() != null;
    }

    /** 400 {@code DUES_COURSE_FREE}: a free course has no aidat. */
    public static ApiException courseFree() {
        return bad("DUES_COURSE_FREE", "A free course has no aidat.");
    }

    /** The amount the form is pre-filled with (Q-R): the enrolment's personal amount, else the course's regular price. The İndirim is never used. */
    public static BigDecimal prefill(CourseEnrolmentEntity e, CourseEntity c) {
        BigDecimal v = e != null && e.getPersonalAmount() != null ? e.getPersonalAmount() : c.getPriceAmount();
        return v.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** {@code amount} differs from the pre-fill (compared by value, 1250.5 equals 1250.50). */
    public static boolean differs(BigDecimal amount, BigDecimal prefill) {
        return amount.compareTo(prefill) != 0;
    }

    /**
     * The discounted price (İndirim) a student may keep as the personal amount (doc 33, Q-R): the course's price with its discount, while the
     * discount is active today. 409 {@code NO_ACTIVE_DISCOUNT} when the course is free or has no active discount.
     */
    public static BigDecimal keptDiscountedPrice(CourseEntity c, LocalDate today) {
        if (Boolean.TRUE.equals(c.getFree()) || c.getPriceAmount() == null
                || !CourseRules.isDiscountActive(c.getDiscountType(), c.getDiscountEndsAt(), today)) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_ACTIVE_DISCOUNT", "The course has no active discount (İndirim), so there is no discounted price to keep.");
        }
        return CourseRules.discountedPrice(c.getDiscountType(), c.getDiscountValue(), c.getPriceAmount());
    }

    // ---------------------------------------------------------------- names for the Excel file

    private static final String[] MONTHS = {"Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"};

    public static String monthName(LocalDate d) {
        return MONTHS[d.getMonthValue() - 1] + " " + d.getYear();
    }

    private static String day(LocalDate d) {
        return String.format("%02d.%02d.%d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
    }

    /** The period in words ("Ekim 2026", "Ekim 2026 - Eylül 2027", "Eylül 2026 - Ocak 2027", "Güz dönemi (14.09.2026)", "10.03.2026", "Tek seferlik"). */
    public static String periodText(DuesPaymentEntity d) {
        String text = d.getPeriodEnd() == null ? null : termText(d.getPeriodStart(), d.getPeriodEnd());
        if (text != null) {
            return d.getPeriodLabel() == null ? text : d.getPeriodLabel() + " (" + text + ")";
        }
        return periodText(d.getBillingPeriod(), d.getPeriodStart(), d.getPeriodLabel());
    }

    /** Whole months by their names, other terms by their days. */
    private static String termText(LocalDate start, LocalDate end) {
        boolean months = start.getDayOfMonth() == 1 && end.equals(end.with(TemporalAdjusters.lastDayOfMonth()));
        String from = months ? monthName(start) : day(start);
        String to = months ? monthName(end) : day(end);
        return from.equals(to) ? from : from + " - " + to;
    }

    private static String periodText(BillingPeriod billing, LocalDate start, String label) {
        return switch (billing) {
            case MONTHLY -> monthName(start);
            case YEARLY -> monthName(start) + " - " + monthName(start.plusMonths(11));
            case PER_TERM -> (label == null ? "Dönem" : label) + " (" + day(start) + ")";
            case PER_SESSION -> day(start);
            case ONE_TIME -> "Tek seferlik";
        };
    }
}
