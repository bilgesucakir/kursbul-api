package com.kursbul.api.service.membership;

import com.kursbul.api.dto.membership.EntitlementResponse;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import java.util.List;
import java.util.UUID;

/**
 * What the plan of a provider allows (doc 12 section 12, doc 27). The plan is the one that applies now: the running
 * membership (STARTER or PRO, also in its free trial: the trial has the entitlements of its plan), else (state NONE) STARTER. While {@code kursbul.membership.enforce} is off every
 * provider reads as PRO and the {@code require...} gates do nothing. Never hard-code plan or provider-type checks.
 */
public interface EntitlementService {

    /** Is the feature (or limit key) switched on for the provider? */
    boolean check(UUID providerId, FeatureKey key);

    /** The numeric limit of a {@code MAX_*} key; null = unlimited. */
    Integer limit(UUID providerId, FeatureKey key);

    /** Gate for an on / off feature: 403 {@code PLAN_FEATURE_NOT_INCLUDED}. Does nothing while enforcement is off. */
    void require(UUID providerId, FeatureKey key);

    /**
     * Gate for adding one more of something: 403 {@code PLAN_LIMIT_REACHED} when {@code current} already reached the limit.
     * Existing data above a limit (after a downgrade) stays; only new additions are blocked. Does nothing while enforcement is off.
     */
    void requireBelowLimit(UUID providerId, FeatureKey key, long current);

    /** The entitlements with the numbers in use (for the membership endpoint). */
    List<EntitlementResponse> list(UUID providerId);
}
