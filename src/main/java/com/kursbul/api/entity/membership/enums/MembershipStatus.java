package com.kursbul.api.entity.membership.enums;

/** The status of a stored membership. The free period is not a row (doc 27). */
public enum MembershipStatus {
    /** Paid until {@code expires_at}. */
    ACTIVE,
    /** The renewal payment failed; access continues until {@code grace_expires_at}. */
    GRACE,
    EXPIRED,
    /** Refund, store revoke, or the payer left the provider (doc 09 Q58). */
    REVOKED
}
