package com.kursbul.api.util.auth;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * One-time recovery codes of an admin (docs 13 and 23): 10 characters from a 32-letter alphabet without look-alikes (50 bits), shown as
 * {@code ABCDE-FGHJK}. {@link #normalise} turns what a person typed (any case, spaces, dashes) into the form that is hashed.
 */
public final class RecoveryCodes {

    public static final String HASH_PURPOSE = "admin-recovery";
    public static final int LENGTH = 10;

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private RecoveryCodes() {
    }

    /** A new code in its normalised form (what is hashed). */
    public static String generate() {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** {@code ABCDEFGHJK} as {@code ABCDE-FGHJK}. */
    public static String display(String normalised) {
        return normalised.substring(0, 5) + "-" + normalised.substring(5);
    }

    /** Upper case, only letters and digits. */
    public static String normalise(String typed) {
        StringBuilder sb = new StringBuilder();
        for (char c : typed.toUpperCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
