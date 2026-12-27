package com.kursbul.api.dto.dues;

/** The fixed sort whitelist of the list of payments (doc 33 section 8b). {@code sort} left out is {@link #PAID_ON_DESC}; any other value is 400 {@code INVALID_REQUEST}. */
public enum DuesRecordSort {
    /** The latest payment date first, then student name. */
    PAID_ON_DESC,
    /** The earliest payment date first, then student name. */
    PAID_ON_ASC,
    /** The smallest amount first, then the latest payment. */
    AMOUNT_ASC,
    /** The largest amount first, then the latest payment. */
    AMOUNT_DESC,
    /** Student name A to Z (first name, then last name, Turkish letters folded), then the latest payment. */
    NAME_ASC,
    /** Student name Z to A, then the latest payment. */
    NAME_DESC
}
