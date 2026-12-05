package com.kursbul.api.service.stats.support;

import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * THE check point for plan gating of the provider stats (doc 09 Q59, doc 08 "Plans and feature gating"). Stats belong to the
 * "package with stats"; the entitlements are not enforced anywhere yet, so this currently allows everything. When the plan
 * tables are used, this one method asks {@code EntitlementService.check(providerId, feature)} (feature keys
 * {@code STATS_FUNNEL}, {@code STATS_DEMAND_INSIGHTS} ... in doc 12 section 12) and throws 403 {@code FEATURE_NOT_IN_PLAN}.
 * Every stats service calls it first, so no endpoint can forget it.
 */
@Component
public class StatsEntitlements {

    /** The parts of the stats that a plan may switch on or off. */
    public enum StatsFeature {
        OVERVIEW,
        FUNNEL,
        APPLICATIONS,
        WHO_APPLIES,
        DEMAND_INSIGHTS,
        /** The Excel and PDF exports (doc 24). */
        EXPORTS
    }

    /** Currently always allows. */
    public void requireStats(UUID providerId, StatsFeature feature) {
        // Intentionally empty until entitlements are enforced (doc 22).
    }
}
