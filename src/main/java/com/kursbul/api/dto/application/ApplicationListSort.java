package com.kursbul.api.dto.application;

/**
 * The fixed sort whitelist of the provider's application list (doc 19). {@code sort} left out is {@link #NEWEST}. Any other
 * value is 400 {@code INVALID_REQUEST}.
 */
public enum ApplicationListSort {
    /** Latest submitted first. */
    NEWEST,
    /** Earliest submitted first. */
    OLDEST,
    /** Applicant's first name, then last name, A to Z, Turkish letters folded ({@code fold_tr}). */
    NAME_ASC,
    /** The same, Z to A. */
    NAME_DESC,
    /** By status in the order of the flow (SUBMITTED, IN_REVIEW, TRYOUT_PENDING, ACCEPTED, REJECTED, WITHDRAWN, LEFT, REMOVED, COURSE_DELETED), newest first inside a status. */
    STATUS
}
