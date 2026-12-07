package com.kursbul.api.dto.auth;

/** Whether two-factor is on for an admin, whether an enrolment was started but not confirmed, and how many recovery codes are left. */
public record TwoFactorStatusResponse(boolean enabled, boolean enrolmentPending, long recoveryCodesRemaining) {
}
