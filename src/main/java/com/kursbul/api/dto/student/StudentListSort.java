package com.kursbul.api.dto.student;

/** The fixed sort whitelist of the student list (doc 30). {@code sort} left out is {@link #NAME_ASC}; any other value is 400 {@code INVALID_REQUEST}. */
public enum StudentListSort {
    /** First name, then last name, A to Z, Turkish letters folded ({@code fold_tr}). */
    NAME_ASC,
    /** The same, Z to A. */
    NAME_DESC,
    /** Latest added first. */
    NEWEST
}
