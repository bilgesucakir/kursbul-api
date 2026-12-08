package com.kursbul.api.util.equipment;

import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The pure rules of equipment (doc 34): the match key of a name (Turkish lower-casing, nothing else), the clean-up of names and notes, the limits and
 * the parsing of a quantity cell.
 */
public final class EquipmentRules {

    /** The most characters of a Malzeme tipi. */
    public static final int NAME_MAX = 100;
    public static final int NOTE_MAX = 500;
    /** The most pieces in one request (give-out, increase, adjustment) or one file row. */
    public static final int MAX_QUANTITY = 1_000_000;
    /** The most pieces an item may hold in total (the database check has the same number). */
    public static final int MAX_TOTAL = 10_000_000;
    /** The most students in one give-out request. */
    public static final int MAX_STUDENTS = 200;
    /** The most rows a history page may reach into (page times size). */
    public static final int MAX_HISTORY_WINDOW = 10_000;
    /** The most rows of the "who holds what" sheet. */
    public static final int MAX_EXPORT_ROWS = 50_000;

    private static final Locale TURKISH = Locale.forLanguageTag("tr");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cc}");
    private static final Pattern PLAIN_INT = Pattern.compile("[+-]?\\d{1,30}");
    private static final Pattern ZERO_DECIMAL = Pattern.compile("[+-]?\\d{1,30}[.,]0{1,2}");
    private static final Pattern ANY_NUMBER = Pattern.compile("[+-]?(\\d+([.,]\\d*)?|[.,]\\d+)([eE][+-]?\\d+)?");

    /** The reasons a kurum may pick by hand on the adjustment endpoint (the others are written by the server). */
    public static final Set<AdjustmentReason> MANUAL_REASONS = EnumSet.of(AdjustmentReason.LOST, AdjustmentReason.DAMAGED, AdjustmentReason.COUNT_CORRECTION);

    private EquipmentRules() {
    }

    /**
     * The match key: the name without white space at both ends, composed (NFC), lower-cased with the Turkish rules (dotted capital I to i, capital I to
     * dotless i). Inner spaces and accents stay: "Antrenman çantası" and "Antrenman çantaları" are two types. Null stays null.
     */
    public static String nameKey(String name) {
        if (name == null) {
            return null;
        }
        return Normalizer.normalize(trimEnds(name), Normalizer.Form.NFC).toLowerCase(TURKISH);
    }

    /** White space at both ends, also no-break and other Unicode spaces, is dropped; nothing else is touched. */
    public static String trimEnds(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isSpace(value.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '﻿';
    }

    /** The reason codes of a row or a name that is not acceptable. */
    public enum Problem {
        NAME_REQUIRED, NAME_TOO_LONG, NAME_INVALID, NOTE_TOO_LONG, NOTE_INVALID
    }

    /** The name after {@link #trimEnds}, or null when blank. */
    public static String cleanName(String raw) {
        if (raw == null) {
            return null;
        }
        String t = trimEnds(raw);
        return t.isEmpty() ? null : t;
    }

    /** The problem of a cleaned name (null = fine). */
    public static Problem nameProblem(String cleaned) {
        if (cleaned == null) {
            return Problem.NAME_REQUIRED;
        }
        if (cleaned.length() > NAME_MAX) {
            return Problem.NAME_TOO_LONG;
        }
        if (CONTROL.matcher(cleaned).find()) {
            return Problem.NAME_INVALID;
        }
        return null;
    }

    /** The note after {@link #trimEnds}, or null when blank. */
    public static String cleanNote(String raw) {
        return cleanName(raw);
    }

    /** The problem of a cleaned note (null = fine). Line breaks are allowed in a note, other control characters are not. */
    public static Problem noteProblem(String cleaned) {
        if (cleaned == null) {
            return null;
        }
        if (cleaned.length() > NOTE_MAX) {
            return Problem.NOTE_TOO_LONG;
        }
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') {
                return Problem.NOTE_INVALID;
            }
        }
        return null;
    }

    /** The result of reading a quantity cell: a number, or the reason code why not. */
    public record Quantity(Integer value, String errorCode) {
        public boolean ok() {
            return value != null;
        }
    }

    /**
     * Reads a quantity cell: whole numbers from 0 to {@link #MAX_QUANTITY}. "50", " 50 " and "50.0" or "50,00" are 50. Codes: QUANTITY_REQUIRED (empty),
     * QUANTITY_NOT_A_NUMBER (text), QUANTITY_NOT_INTEGER (a fraction, or a thousands separator such as "1.000" that cannot be read safely),
     * QUANTITY_NEGATIVE, QUANTITY_TOO_LARGE.
     */
    public static Quantity parseQuantity(String raw) {
        String t = raw == null ? "" : trimEnds(raw);
        if (t.isEmpty()) {
            return new Quantity(null, "QUANTITY_REQUIRED");
        }
        BigDecimal number;
        if (PLAIN_INT.matcher(t).matches()) {
            number = new BigDecimal(t);
        } else if (ZERO_DECIMAL.matcher(t).matches()) {
            number = new BigDecimal(t.replace(',', '.')).setScale(0, java.math.RoundingMode.UNNECESSARY);
        } else if (ANY_NUMBER.matcher(t).matches()) {
            try {
                BigDecimal d = new BigDecimal(t.replace(',', '.'));
                return new Quantity(null, d.signum() < 0 ? "QUANTITY_NEGATIVE" : "QUANTITY_NOT_INTEGER");
            } catch (NumberFormatException e) {
                return new Quantity(null, "QUANTITY_NOT_A_NUMBER");
            }
        } else {
            return new Quantity(null, "QUANTITY_NOT_A_NUMBER");
        }
        if (number.signum() < 0) {
            return new Quantity(null, "QUANTITY_NEGATIVE");
        }
        if (number.compareTo(BigDecimal.valueOf(MAX_QUANTITY)) > 0) {
            return new Quantity(null, "QUANTITY_TOO_LARGE");
        }
        return new Quantity(number.intValueExact(), null);
    }
}
