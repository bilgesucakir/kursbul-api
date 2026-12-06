package com.kursbul.api.dto.membership;

import com.kursbul.api.entity.plan.enums.FeatureKey;

/**
 * One entitlement of the effective plan. {@code limit} (null = unlimited) and {@code used} are only set for the
 * {@code MAX_*} keys.
 */
public record EntitlementResponse(FeatureKey key, boolean enabled, Integer limit, Long used) {
}
