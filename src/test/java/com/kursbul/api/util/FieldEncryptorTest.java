package com.kursbul.api.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class FieldEncryptorTest {

    private static byte[] key(int fill) {
        byte[] k = new byte[32];
        java.util.Arrays.fill(k, (byte) fill);
        return k;
    }

    private final FieldEncryptor encryptor = new FieldEncryptor("v1", Map.of("v1", key(1)));

    @Test
    void roundTrip() {
        String secret = "apple-refresh-token-ünïcödé-🙂";
        String stored = encryptor.encrypt(secret);
        assertThat(stored).startsWith("v1:").doesNotContain("apple");
        assertThat(encryptor.decrypt(stored)).isEqualTo(secret);
    }

    @Test
    void sameInputGivesDifferentCiphertextEachTime() {
        assertThat(encryptor.encrypt("x")).isNotEqualTo(encryptor.encrypt("x"));
    }

    @Test
    void tamperedCiphertextIsDetected() {
        String stored = encryptor.encrypt("secret-value");
        int last = stored.length() - 3;
        char c = stored.charAt(last);
        String tampered = stored.substring(0, last) + (c == 'A' ? 'B' : 'A') + stored.substring(last + 1);
        assertThatThrownBy(() -> encryptor.decrypt(tampered)).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);
    }

    @Test
    void swappedKeyVersionTruncationAndGarbageAreRejected() {
        FieldEncryptor two = new FieldEncryptor("v2", Map.of("v1", key(1), "v2", key(1)));
        String stored = encryptor.encrypt("secret-value");
        // Same key bytes, but the version label is part of the authenticated data.
        assertThatThrownBy(() -> two.decrypt("v2:" + stored.substring(3))).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);
        assertThatThrownBy(() -> encryptor.decrypt("v9:" + stored.substring(3))).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);
        assertThatThrownBy(() -> encryptor.decrypt(stored.substring(0, 8))).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);
        assertThatThrownBy(() -> encryptor.decrypt("no-separator")).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);
        assertThatThrownBy(() -> encryptor.decrypt(null)).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);
    }

    @Test
    void wrongKeyCannotDecryptAndOldVersionsStillWorkAfterRotation() {
        String stored = encryptor.encrypt("secret-value");
        FieldEncryptor otherKey = new FieldEncryptor("v1", Map.of("v1", key(2)));
        assertThatThrownBy(() -> otherKey.decrypt(stored)).isInstanceOf(FieldEncryptor.FieldDecryptionException.class);

        FieldEncryptor rotated = new FieldEncryptor("v2", Map.of("v1", key(1), "v2", key(2)));
        assertThat(rotated.decrypt(stored)).isEqualTo("secret-value");
        assertThat(rotated.encrypt("new")).startsWith("v2:");
    }

    @Test
    void keysMustBe32Bytes() {
        assertThatThrownBy(() -> new FieldEncryptor("v1", Map.of("v1", new byte[16]))).isInstanceOf(IllegalArgumentException.class);
    }
}
