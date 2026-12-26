package com.kursbul.api.util.export;

import com.kursbul.api.util.Text;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * ASCII-safe file names: {@code <what>-<course>-<day>.<ext>}, for example {@code basvurular-yuzme-26-12-2026.xlsx}. The day is the day of the
 * download, as day-month-year (owner decision 2026-12-26), so a kurum can tell its files apart. Nothing from the user ends up in a header unfiltered.
 */
public final class ExportNames {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd-MM-uuuu");

    private ExportNames() {
    }

    /** Lower case ASCII letters, digits and single dashes; Turkish letters are folded; at most 40 characters; "kurs" when nothing is left. */
    static String slug(String name) {
        String folded = Text.fold(name == null ? "" : name);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < folded.length() && sb.length() < 40; i++) {
            char c = folded.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(c);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                sb.append('-');
            }
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '-') {
            sb.setLength(sb.length() - 1);
        }
        return sb.length() == 0 ? "kurs" : sb.toString();
    }

    public static String applicants(String courseName, LocalDate today) {
        return name("basvurular", courseName, today) + ".xlsx";
    }

    /** {@code courseName} null = the provider-wide file. */
    public static String attendance(String courseName, LocalDate today) {
        return name("yoklama", courseName, today) + ".xlsx";
    }

    /** {@code courseName} null = the provider-wide file. */
    public static String dues(String courseName, LocalDate today) {
        return name("aidat", courseName, today) + ".xlsx";
    }

    /** The equipment file of a provider (who holds what and the stock list). */
    public static String equipment(LocalDate today) {
        return name("malzeme", null, today) + ".xlsx";
    }

    public static String stats(LocalDate today) {
        return name("istatistikler", null, today) + ".xlsx";
    }

    /** The PDF report keeps its period in the name: the monthly email job makes it for a month that is over. */
    public static String summary(LocalDate from, LocalDate to) {
        return "kursbul-ozet-rapor-" + from + "-" + to + ".pdf";
    }

    private static String name(String what, String courseName, LocalDate today) {
        return what + "-" + (courseName == null ? "" : slug(courseName) + "-") + DAY.format(today);
    }
}
