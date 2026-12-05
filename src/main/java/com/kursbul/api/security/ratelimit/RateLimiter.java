package com.kursbul.api.security.ratelimit;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Fixed-window counters in memory (one instance only for now: counters reset on restart and are not shared between
 * instances, see docs/13-auth.md). Keys are hashed so no email address or IP stays in memory as text, and so
 * key length is bounded. Expired windows are removed by a sweep that runs at most once a minute, and the number
 * of tracked keys is capped: a full table answers 429 for new keys instead of growing without limit.
 */
@Component
public class RateLimiter {

    private record Window(long startMillis, long durationMillis, int count) {
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicLong lastSweep = new AtomicLong();
    private final Clock clock;
    private final int maxKeys;

    public RateLimiter(Clock clock, RateLimitProperties props) {
        this.clock = clock;
        this.maxKeys = props.maxTrackedKeys();
    }

    /**
     * Counts one hit and throws 429 when the limit of this window is used up.
     *
     * @param bucket the rule, for example "login-ip"
     * @param key    who is limited (IP, account id, normalised email)
     */
    public void check(String bucket, String key, int limit, Duration window) {
        long now = clock.millis();
        sweep(now);
        String mapKey = bucket + ":" + digest(key);
        if (!windows.containsKey(mapKey) && windows.size() >= maxKeys) {
            throw tooMany(window.toSeconds());
        }
        long windowMs = window.toMillis();
        Window result = windows.compute(mapKey, (k, w) -> {
            if (w == null || now - w.startMillis() >= w.durationMillis()) {
                return new Window(now, windowMs, 1);
            }
            return new Window(w.startMillis(), w.durationMillis(), w.count() + 1);
        });
        if (result.count() > limit) {
            long retry = Math.max(1, (result.startMillis() + result.durationMillis() - now + 999) / 1000);
            throw tooMany(retry);
        }
    }

    /** Number of tracked keys (for tests). */
    public int size() {
        return windows.size();
    }

    private void sweep(long now) {
        long last = lastSweep.get();
        if (now - last < 60_000 || !lastSweep.compareAndSet(last, now)) {
            return;
        }
        windows.entrySet().removeIf(e -> now - e.getValue().startMillis() >= e.getValue().durationMillis());
    }

    private static ApiException tooMany(long retryAfterSeconds) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                "Too many requests. Please wait and try again.", retryAfterSeconds);
    }

    private static String digest(String key) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().withoutPadding().encodeToString(d);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
