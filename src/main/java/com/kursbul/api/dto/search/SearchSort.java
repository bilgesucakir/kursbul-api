package com.kursbul.api.dto.search;

/** Sort orders of the public course search (doc 18). No paid or featured placement exists. */
public enum SearchSort {
    /** Nearest first. Needs {@code lat} and {@code lng}; courses without a venue come last. */
    DISTANCE,
    /** Cheapest first, by the monthly-equivalent price. Free courses first, courses without a comparable price last. */
    PRICE,
    /** Most recently published first. */
    NEWEST,
    /** Best text match first. Needs {@code q}. */
    RELEVANCE
}
