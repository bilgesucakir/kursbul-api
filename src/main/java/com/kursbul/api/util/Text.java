package com.kursbul.api.util;

import java.util.Locale;

/** Small input clean-up helpers for DTOs. */
public final class Text {

    /**
     * A person's first or last name after {@link #normalizeName}: starts with a letter, then letters (any language,
     * with accents), spaces, apostrophes, hyphens and dots. Rejects names made of digits, symbols or invisible characters.
     */
    public static final String PERSON_NAME = "^\\p{L}[\\p{L}\\p{M} .'\u2019-]*$";

    /** Email shape on top of {@code @Email}: one @, no spaces, and a dot in the domain (so "a@b" is refused). */
    public static final String EMAIL = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

    private Text() {
    }

    /** Trim and lower-case (Locale.ROOT, so the Turkish dotless i rule does not apply). Null stays null. */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /** Trim and collapse runs of whitespace (including no-break spaces) to one space. Null stays null. */
    public static String normalizeName(String value) {
        return value == null ? null : value.replaceAll("[\\s\u00A0\u2007\u202F]+", " ").trim();
    }

    /** {@link #normalizeName}, then null when empty or not a valid {@link #PERSON_NAME} (for optional names from Apple). */
    public static String nameOrNull(String value) {
        String n = normalizeName(value);
        return n == null || n.isEmpty() || n.length() > 100 || !n.matches(PERSON_NAME) ? null : n;
    }

    public static String trim(String value) {
        return value == null ? null : value.trim();
    }

    /** Trimmed, or null when empty. */
    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static final String FOLD_FROM = "İIıŞşĞğÜüÖöÇçâîûÂÎÛ";
    private static final String FOLD_TO = "iiissgguuooccaiuaiu";

    /**
     * Search folding, the Java twin of the SQL function {@code fold_tr} (migration V11): the Turkish letters (and the
     * dotted / dotless i pair, in both cases) become their ASCII look-alikes, everything else is lower-cased. The
     * replacement runs first, so the result never depends on the JVM or database locale. Null stays null.
     */
    public static String fold(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            int at = FOLD_FROM.indexOf(c);
            sb.append(at >= 0 ? FOLD_TO.charAt(at) : Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /** Escapes backslash, percent and underscore so user text is literal inside a LIKE pattern that uses an escape character of backslash. */
    public static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
