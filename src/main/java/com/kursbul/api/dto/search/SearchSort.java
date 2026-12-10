package com.kursbul.api.dto.search;

/** Sort orders of the public course search (doc 18). No paid or featured placement exists. */
public enum SearchSort {
    /** Nearest first. Needs {@code lat} and {@code lng}; courses without a venue come last. */
    DISTANCE,
    /** Cheapest first, by the monthly-equivalent price. Free courses first, courses without a comparable price last. */
    PRICE,
    /** Most expensive first, by the same monthly-equivalent price. Free courses come after every priced course, courses without a comparable price last. */
    PRICE_DESC,
    /** Most recently published first. */
    NEWEST,
    /** Earliest published first. */
    OLDEST,
    /** Course name A to Z, Turkish letters folded (c and ç sort together, then by the exact name). */
    NAME_ASC,
    /** Course name Z to A, same folding. */
    NAME_DESC,
    /** Best text match first. Needs {@code q}. */
    RELEVANCE
}
