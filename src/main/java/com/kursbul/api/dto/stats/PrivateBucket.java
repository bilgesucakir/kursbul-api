package com.kursbul.api.dto.stats;

/**
 * A range of ages or grades with its count. {@code to} is null for "and older". After merging small ranges, {@code from}
 * and {@code to} may cover several of the usual bands. {@code count} is null and {@code suppressed} true only when the
 * whole group is smaller than 5.
 */
public record PrivateBucket(int from, Integer to, Long count, boolean suppressed) {
}
