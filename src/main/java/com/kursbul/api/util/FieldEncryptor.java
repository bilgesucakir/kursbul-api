package com.kursbul.api.util;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM encryption for single database fields (for example the Apple refresh token in part 2 of auth).
 * <p>Stored format: {@code <keyVersion>:<base64url(iv || ciphertext || tag)>}, for example {@code v1:AbC...}.
 * A fresh random 12-byte IV is used for every encryption. The key version prefix allows key rotation: new values
 * are written with the current version, old values are still read with the key named in their prefix.
 * Any change to the stored text (tampering) makes decryption fail with {@link FieldDecryptionException}.
 */
public final class FieldEncryptor {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String currentVersion;
    private final Map<String, SecretKeySpec> keys;

    /**
     * @param currentVersion version label used for new values, for example {@code "v1"} (no ':' allowed)
     * @param keys           version label to 32-byte key; must contain {@code currentVersion}
     */
    public FieldEncryptor(String currentVersion, Map<String, byte[]> keys) {
        if (currentVersion == null || currentVersion.isBlank() || currentVersion.contains(":")) {
            throw new IllegalArgumentException("Invalid key version label");
        }
        if (!keys.containsKey(currentVersion)) {
            throw new IllegalArgumentException("The current key version has no key");
        }
        Map<String, SecretKeySpec> copy = new java.util.HashMap<>();
        keys.forEach((version, key) -> {
            if (key == null || key.length != 32) {
                throw new IllegalArgumentException("Encryption keys must be exactly 32 bytes (AES-256)");
            }
            copy.put(version, new SecretKeySpec(key, "AES"));
        });
        this.currentVersion = currentVersion;
        this.keys = Map.copyOf(copy);
    }

    public String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(currentVersion), new GCMParameterSpec(TAG_BITS, iv));
            // The key version is authenticated too, so it cannot be swapped without detection.
            cipher.updateAAD(currentVersion.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return currentVersion + ":" + Base64.getUrlEncoder().withoutPadding().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public String decrypt(String stored) {
        int sep = stored == null ? -1 : stored.indexOf(':');
        if (sep <= 0) {
            throw new FieldDecryptionException();
        }
        String version = stored.substring(0, sep);
        SecretKeySpec key = keys.get(version);
        if (key == null) {
            throw new FieldDecryptionException();
        }
        try {
            byte[] data = Base64.getUrlDecoder().decode(stored.substring(sep + 1));
            if (data.length <= IV_BYTES) {
                throw new FieldDecryptionException();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            cipher.updateAAD(version.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new FieldDecryptionException();
        }
    }

    /** The stored value is damaged, was changed, or was made with an unknown key. No details on purpose. */
    public static class FieldDecryptionException extends RuntimeException {
        public FieldDecryptionException() {
            super("Stored value could not be decrypted", null, false, false);
        }
    }
}
