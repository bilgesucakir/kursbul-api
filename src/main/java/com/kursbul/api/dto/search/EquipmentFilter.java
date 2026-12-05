package com.kursbul.api.dto.search;

/** The "equipment" choice filter (doc 04). */
public enum EquipmentFilter {
    /** No equipment needed. */
    NONE_NEEDED,
    /** Equipment is needed and the course provides it. */
    PROVIDED,
    /** Equipment can be rented. */
    RENTAL
}
