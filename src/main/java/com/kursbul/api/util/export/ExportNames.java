package com.kursbul.api.util.export;

import com.kursbul.api.util.Text;
import java.time.LocalDate;

/** ASCII-safe file names: {@code kursbul-<slug>-<what>-<date>.<ext>}. Nothing from the user ends up in a header unfiltered. */
public final class ExportNames {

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

    public static String applicants(String courseName, LocalDate day) {
        return "kursbul-" + slug(courseName) + "-basvurular-" + day + ".xlsx";
    }

    /** {@code courseName} null = the provider-wide file. */
    public static String attendance(String courseName, LocalDate from, LocalDate to) {
        return "kursbul-" + (courseName == null ? "" : slug(courseName) + "-") + "yoklama-" + from + (to.equals(from) ? "" : "-" + to) + ".xlsx";
    }

    /** {@code courseName} null = the provider-wide file. */
    public static String dues(String courseName, LocalDate from, LocalDate to) {
        return "kursbul-" + (courseName == null ? "" : slug(courseName) + "-") + "aidat-" + from + (to.equals(from) ? "" : "-" + to) + ".xlsx";
    }

    /** The equipment file of a provider (who holds what and the stock list). */
    public static String equipment(LocalDate day) {
        return "kursbul-malzeme-" + day + ".xlsx";
    }

    public static String stats(LocalDate from, LocalDate to) {
        return "kursbul-istatistikler-" + from + "-" + to + ".xlsx";
    }

    public static String summary(LocalDate from, LocalDate to) {
        return "kursbul-ozet-rapor-" + from + "-" + to + ".pdf";
    }
}
