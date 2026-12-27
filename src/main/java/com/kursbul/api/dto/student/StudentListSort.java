package com.kursbul.api.dto.student;

/** The fixed sort whitelist of the student list (doc 30). {@code sort} left out is {@link #NAME_ASC}; any other value is 400 {@code INVALID_REQUEST}. */
public enum StudentListSort {
    /** First name, then last name, A to Z, Turkish letters folded ({@code fold_tr}). */
    NAME_ASC,
    /** The same, Z to A. */
    NAME_DESC,
    /** Latest added first. */
    NEWEST,
    /** Youngest first, then by name. */
    AGE_ASC,
    /** Oldest first, then by name. */
    AGE_DESC,
    /** By the name of the open course (the first by name when there are several; the filtered course with {@code courseId}), then by student name. No open course: last. */
    COURSE_ASC,
    /** The same, course names Z to A; students with no open course are still last. */
    COURSE_DESC
}
