package com.kursbul.api.util.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.OptionalLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Time-based one-time passwords, RFC 6238 (HOTP of RFC 4226 over the 30-second step counter): HMAC-SHA1, 6 digits, 30 seconds.
 * Written with {@code javax.crypto} only (docs 13 and 23). Nothing here logs or keeps a secret.
 * <p>Verification accepts the current step and one step either side (clock drift of a phone), and refuses any step at or below the
 * step of the newest code already accepted, so one code works once.
 */
public final class Totp {

    public static final int DIGITS = 6;
    public static final int PERIOD_SECONDS = 30;
    public static final int SECRET_BYTES = 20;
    /** Steps accepted before and after the current one. */
    public static final int DRIFT_STEPS = 1;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private Totp() {
    }

    public static byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    /** The step counter of an instant: unix seconds / 30. */
    public static long stepOf(Instant at) {
        return Math.floorDiv(at.getEpochSecond(), PERIOD_SECONDS);
    }

    /** The 6-digit code of a step (zero padded). */
    public static String code(byte[] secret, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] counter = new byte[8];
            long c = step;
            for (int i = 7; i >= 0; i--) {
                counter[i] = (byte) (c & 0xff);
                c >>>= 8;
            }
            byte[] h = mac.doFinal(counter);
            int offset = h[h.length - 1] & 0x0f;
            int binary = ((h[offset] & 0x7f) << 24) | ((h[offset + 1] & 0xff) << 16) | ((h[offset + 2] & 0xff) << 8) | (h[offset + 3] & 0xff);
            int otp = binary % 1_000_000;
            return String.format(Locale.ROOT, "%06d", otp);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA1 is not available", e);
        }
    }

    /**
     * The step the code belongs to when it is valid at {@code now} and newer than {@code lastUsedStep}; empty otherwise. All
     * candidate steps are always computed and compared in constant time, so the time taken does not tell which one matched.
     */
    public static OptionalLong acceptedStep(byte[] secret, String presented, Instant now, long lastUsedStep) {
        if (presented == null || presented.length() != DIGITS) {
            return OptionalLong.empty();
        }
        byte[] given = presented.getBytes(StandardCharsets.UTF_8);
        long current = stepOf(now);
        long found = -1;
        for (long step = current - DRIFT_STEPS; step <= current + DRIFT_STEPS; step++) {
            boolean same = MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.UTF_8), given);
            if (same && step > lastUsedStep && step > found) {
                found = step;
            }
        }
        return found < 0 ? OptionalLong.empty() : OptionalLong.of(found);
    }

    /** RFC 4648 Base32, upper case, no padding (what authenticator apps expect). */
    public static String base32(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                out.append(BASE32.charAt((buffer >> (bits - 5)) & 0x1f));
                bits -= 5;
            }
            buffer &= (1 << bits) - 1;
        }
        if (bits > 0) {
            out.append(BASE32.charAt((buffer << (5 - bits)) & 0x1f));
        }
        return out.toString();
    }

    /** Inverse of {@link #base32}. @throws IllegalArgumentException for a character outside the alphabet */
    public static byte[] fromBase32(String text) {
        int buffer = 0;
        int bits = 0;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (char ch : text.toUpperCase(Locale.ROOT).toCharArray()) {
            int v = BASE32.indexOf(ch);
            if (v < 0) {
                throw new IllegalArgumentException("Not Base32");
            }
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xff);
                bits -= 8;
                buffer &= (1 << bits) - 1;
            }
        }
        return out.toByteArray();
    }

    /** The {@code otpauth://} address an authenticator app reads from the QR code. {@code issuer} and {@code label} are URL-encoded. */
    public static String otpauthUri(String issuer, String label, String base32Secret) {
        String i = encode(issuer);
        return "otpauth://totp/" + i + ":" + encode(label) + "?secret=" + base32Secret + "&issuer=" + i
                + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + PERIOD_SECONDS;
    }

    private static String encode(String s) {
        return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
