package com.kursbul.api.entity.membership.enums;

/**
 * What a provider's membership looks like right now (doc 27). The plan (STARTER or PRO) is separate, and so is the free month: a running
 * membership can be in the store's free trial of its plan (owner 2026-12-23: Başlangıç, Başlangıç in the free month, Pro, Pro in the
 * free month).
 */
public enum MembershipState {
    /** A store membership is running (paid, or in the plan's free trial). */
    ACTIVE,
    /** The renewal payment failed; access continues until the grace period ends. */
    GRACE,
    /** No running membership (never bought, expired or revoked): drafts only while the rules are enforced. */
    NONE
}
