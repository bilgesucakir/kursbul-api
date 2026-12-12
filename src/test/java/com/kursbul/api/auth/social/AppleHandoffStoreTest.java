package com.kursbul.api.auth.social;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.config.AppleAndroidProperties;
import com.kursbul.api.service.auth.support.AppleHandoffStore;
import com.kursbul.api.service.auth.support.AppleHandoffStore.Handoff;
import com.kursbul.api.util.TokenHasher;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The in-memory parking place of the Android Apple sign-in: single use, 3 minutes, capped. */
class AppleHandoffStoreTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-12T10:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    private AppleHandoffStore store(int max) {
        return new AppleHandoffStore(new TokenHasher(new byte[32]), clock,
                new AppleAndroidProperties("https://kursbul.app/auth/apple/android", "https://api.kursbul.app/cb", Duration.ofMinutes(3), max));
    }

    private static Handoff h(String token) {
        return new Handoff(token, "code", "Ayse", "Demir");
    }

    @Test
    void codeWorksOnceAndIsLongAndRandom() {
        AppleHandoffStore store = store(10);
        String code = store.put(h("t1"));
        assertThat(code).matches("^[A-Za-z0-9_-]{43}$"); // 32 bytes, Base64url without padding
        assertThat(store.put(h("t1"))).isNotEqualTo(code);
        assertThat(store.take(code)).map(Handoff::idToken).contains("t1");
        assertThat(store.take(code)).isEmpty();
        assertThat(store.take("unknown")).isEmpty();
    }

    @Test
    void codeExpiresAfterThreeMinutes() {
        AppleHandoffStore store = store(10);
        String code = store.put(h("t1"));
        now.set(now.get().plus(Duration.ofMinutes(2)).plusSeconds(59));
        String late = store.put(h("t2"));
        now.set(now.get().plusSeconds(2)); // 3:01 after the first put
        assertThat(store.take(code)).isEmpty();
        assertThat(store.take(late)).isPresent();
    }

    @Test
    void theOldestIsDroppedWhenFull() {
        AppleHandoffStore store = store(2);
        String a = store.put(h("a"));
        String b = store.put(h("b"));
        String c = store.put(h("c"));
        assertThat(store.size()).isEqualTo(2);
        assertThat(store.take(a)).isEmpty();
        assertThat(store.take(b)).isPresent();
        assertThat(store.take(c)).isPresent();
    }

    @Test
    void printingNeverShowsTheValues() {
        assertThat(h("secret-token").toString()).doesNotContain("secret-token").doesNotContain("Demir");
    }
}
