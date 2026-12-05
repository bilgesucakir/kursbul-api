package com.kursbul.api.dto.stats;

/**
 * A count that may be hidden by the minimum group size (5): then {@code count} is null and {@code suppressed} is true
 * (the app shows "&lt;5").
 */
public record PrivateCount(Long count, boolean suppressed) {

    public static PrivateCount of(long n) {
        return new PrivateCount(n, false);
    }

    public static PrivateCount hidden() {
        return new PrivateCount(null, true);
    }
}
