package com.kursbul.api.util.dues;

import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import com.kursbul.api.entity.student.StudentEntity;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Pure rules of the monthly dues reminders (doc 33 section 17): the days of a month, which reminder falls on a day, and which email address a
 * student without an account is reached on.
 */
public final class DuesReminderRules {

    private DuesReminderRules() {
    }

    /** A day past the last day of the month means the last day of that month (30 in February is the 28th or 29th). */
    public static int clamp(int day, YearMonth month) {
        return Math.min(day, month.lengthOfMonth());
    }

    /**
     * The reminder due on {@code today} for a payment period of {@code startDay} to {@code endDay} (both clamped to this month), or null for any
     * other day. FIRST on the first day of the period, LAST on its last day. With start equal to end (after the clamping) there is one reminder: LAST.
     */
    public static DuesReminderKind kindOn(LocalDate today, int startDay, int endDay) {
        YearMonth month = YearMonth.from(today);
        int start = clamp(startDay, month);
        int end = clamp(endDay, month);
        int day = today.getDayOfMonth();
        if (day == end) {
            return DuesReminderKind.LAST;
        }
        return day == start && start != end ? DuesReminderKind.FIRST : null;
    }

    /** Under 18 on {@code today}; an unknown birth date counts as an adult. */
    public static boolean isMinor(LocalDate birthDate, LocalDate today) {
        return birthDate != null && birthDate.plusYears(18).isAfter(today);
    }

    /**
     * The address of a student without an account: a minor is reached on the guardian's email, an adult on their own; each falls back to the other one.
     * Null when the kurum entered neither.
     */
    public static String addressOf(StudentEntity s, LocalDate today) {
        String guardian = blankToNull(s.getGuardianEmail());
        String own = blankToNull(s.getStudentEmail());
        if (isMinor(s.getBirthDate(), today)) {
            return guardian != null ? guardian : own;
        }
        return own != null ? own : guardian;
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
