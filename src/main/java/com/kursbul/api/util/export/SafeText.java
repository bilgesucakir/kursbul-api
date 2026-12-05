package com.kursbul.api.util.export;

import java.util.regex.Pattern;

/**
 * Spreadsheet (formula / CSV) injection guard. Text from users (names, notes, support needs) is only ever written as a
 * string cell, never as a formula; on top of that a text that a spreadsheet program could read as a formula (it starts
 * with {@code = + - @}, a tab or a line break) gets a leading apostrophe, so it also stays harmless after "save as CSV".
 */
final class SafeText {

    /** The longest text a cell can hold is 32 767 characters; stay below it. */
    static final int MAX = 32_000;

    /** Digits with an optional leading plus: a phone number cannot be a formula, so it keeps its plus sign. */
    private static final Pattern PHONE = Pattern.compile("^[+]?[0-9]{7,15}$");

    private SafeText() {
    }

    static String text(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String v = value.length() > MAX ? value.substring(0, MAX) : value;
        char first = v.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r' || first == '\n') {
            return "'" + v;
        }
        return v;
    }

    /** A phone number (digits, maybe a leading plus) as is; anything else goes through {@link #text}. */
    static String phone(String value) {
        if (value != null && PHONE.matcher(value).matches()) {
            return value;
        }
        return text(value);
    }
}
