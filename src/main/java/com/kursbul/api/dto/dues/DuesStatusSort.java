package com.kursbul.api.dto.dues;

/** The fixed sort whitelist of the paid-until view (doc 33 section 8a). {@code sort} left out is {@link #COURSE_ASC}; any other value is 400 {@code INVALID_REQUEST}. */
public enum DuesStatusSort {
    /** Course name A to Z, then student name (Turkish letters folded). */
    COURSE_ASC,
    /** Course name Z to A, then student name A to Z. */
    COURSE_DESC,
    /** Student name A to Z (first name, then last name), then course name. */
    NAME_ASC,
    /** Student name Z to A, then course name. */
    NAME_DESC,
    /** The earliest {@code paidUntil} first; rows without one are last. */
    PAID_UNTIL_ASC,
    /** The latest {@code paidUntil} first; rows without one are last. */
    PAID_UNTIL_DESC,
    /** The smallest {@code amount} first, then student name. */
    AMOUNT_ASC,
    /** The largest {@code amount} first, then student name. */
    AMOUNT_DESC
}
