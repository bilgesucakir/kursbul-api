package com.kursbul.api.util.notification;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** The payment days of an aidat reminder as dates of its month: "1-5 Aralık". */
public final class DuesDates {

    private DuesDates() {
    }

    /**
     * @param periodStart any day of the month ("2026-12-01"); without a readable one only the days are given ("1-5")
     * @param start       first day the kurum set; both days are clamped to the length of the month
     */
    public static String range(String periodStart, int start, int end, boolean turkish) {
        YearMonth month = month(periodStart);
        int last = month == null ? end : Math.min(end, month.lengthOfMonth());
        int first = Math.min(start, last);
        String days = first == last ? String.valueOf(first) : first + "-" + last;
        return month == null ? days
                : days + " " + DateTimeFormatter.ofPattern("MMMM", turkish ? Locale.forLanguageTag("tr-TR") : Locale.UK).format(month);
    }

    private static YearMonth month(String iso) {
        if (iso == null) {
            return null;
        }
        try {
            return YearMonth.from(LocalDate.parse(iso));
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
