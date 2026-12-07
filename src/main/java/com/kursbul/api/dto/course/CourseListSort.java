package com.kursbul.api.dto.course;

/**
 * The fixed sort whitelist of the provider's course list (doc 16). {@code sort} left out is {@link #NEWEST}. Any other value
 * is 400 {@code INVALID_REQUEST}; a client never sends a field name.
 */
public enum CourseListSort {
    /** Latest change first ({@code updatedAt} desc): the order of the list before the sort existed. */
    NEWEST,
    /** Oldest change first. */
    OLDEST,
    /** Course name A to Z, Turkish letters folded ({@code fold_tr}, V11): Çanakkale sorts with C, Işık with I. */
    NAME_ASC,
    /** Course name Z to A. */
    NAME_DESC
}
