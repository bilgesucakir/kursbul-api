package com.kursbul.api.util;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-SHA256 with the server pepper, as lower-case hex. Used for refresh tokens and one-time codes: the database
 * stores only this hash, so a database leak does not give out usable tokens or codes.
 * <p>The input is prefixed with a purpose label (domain separation), so a hash made for one use is never valid for another.
 */
public final class TokenHasher {

    private final SecretKeySpec key;

    public TokenHasher(byte[] pepper) {
        this.key = new SecretKeySpec(pepper, "HmacSHA256");
    }

    public String hash(String purpose, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] out = mac.doFinal((purpose + ":" + value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    /** Constant-time comparison of two hex hashes. */
    public static boolean equal(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
