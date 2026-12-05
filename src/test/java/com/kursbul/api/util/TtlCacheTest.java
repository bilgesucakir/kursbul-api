package com.kursbul.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The in-memory cache used for the OpenStreetMap answers: expiry and the size bound. */
class TtlCacheTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-05T10:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    @Test
    void entriesExpireAfterTheTimeToLive() {
        TtlCache<String, Integer> cache = new TtlCache<>(10, Duration.ofHours(24), clock);
        cache.put("a", 1);

        assertThat(cache.get("a")).contains(1);
        now.set(now.get().plus(Duration.ofHours(23)));
        assertThat(cache.get("a")).contains(1);
        now.set(now.get().plus(Duration.ofHours(2)));
        assertThat(cache.get("a")).isEmpty();
        assertThat(cache.size()).isZero();
    }

    @Test
    void theLeastRecentlyUsedEntryGoesWhenTheCacheIsFull() {
        TtlCache<String, Integer> cache = new TtlCache<>(2, Duration.ofHours(1), clock);
        cache.put("a", 1);
        cache.put("b", 2);
        cache.get("a");
        cache.put("c", 3);

        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.get("a")).contains(1);
        assertThat(cache.get("b")).isEmpty();
        assertThat(cache.get("c")).contains(3);
    }
}
