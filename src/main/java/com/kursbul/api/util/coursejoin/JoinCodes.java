package com.kursbul.api.util.coursejoin;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * The join codes of courses (doc 31): 8 characters from an alphabet without look-alikes (no 0, O, 1, I, L), generated with
 * {@link SecureRandom}. 31 characters over 8 places is about 8.5e11 codes. {@link #normalize} accepts what a person types: spaces,
 * dashes and lower case are fine.
 */
public final class JoinCodes {

    public static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    public static final int LENGTH = 8;

    private JoinCodes() {
    }

    public static String generate(SecureRandom random) {
        StringBuilder b = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            b.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return b.toString();
    }

    /** The stored form of what was typed, or null when it cannot be a code (so no lookup is needed). */
    public static String normalize(String typed) {
        if (typed == null) {
            return null;
        }
        String s = typed.replaceAll("[\s-]", "").toUpperCase(Locale.ROOT);
        if (s.length() != LENGTH) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            if (ALPHABET.indexOf(s.charAt(i)) < 0) {
                return null;
            }
        }
        return s;
    }
}
