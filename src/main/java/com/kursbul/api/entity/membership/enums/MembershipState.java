package com.kursbul.api.entity.membership.enums;

/** What a provider's membership looks like right now (doc 27). The free period is computed, never stored. */
public enum MembershipState {
    /** Inside the free period after the provider was created. */
    FREE_PERIOD,
    /** A paid membership is running. */
    ACTIVE,
    /** The renewal payment failed; access continues until the grace period ends. */
    GRACE,
    /** Free period over and no running membership (expired or never bought). */
    NONE
}
