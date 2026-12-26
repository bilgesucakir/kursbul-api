package com.kursbul.api.util.export;

import com.kursbul.api.dto.stats.StatsPeriod;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Static helpers shared by the export services. */
public final class ExportSupport {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.uuuu");

    private ExportSupport() {
    }

    /** 26.12.2026 */
    public static String day(LocalDate day) {
        return DAY.format(day);
    }

    /** "01.09.2026 – 26.12.2026", or one day. */
    public static String range(LocalDate from, LocalDate to) {
        return from.equals(to) ? day(from) : day(from) + " – " + day(to);
    }

    /** The first day of every month from the month of {@code first} to the month of {@code last}; empty when one of them is null. */
    public static List<LocalDate> months(LocalDate first, LocalDate last) {
        List<LocalDate> months = new ArrayList<>();
        if (first != null && last != null) {
            for (LocalDate m = first.withDayOfMonth(1); !m.isAfter(last); m = m.plusMonths(1)) {
                months.add(m);
            }
        }
        return months;
    }

    public static Map<String, Object> periodDetails(StatsPeriod period) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", period.from().toString());
        details.put("to", period.to().toString());
        return details;
    }
}
