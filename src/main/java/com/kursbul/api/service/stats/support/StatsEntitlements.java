package com.kursbul.api.service.stats.support;

import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.service.membership.EntitlementService;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * THE check point for plan gating of the provider stats and exports (doc 09 Q53 / Q59, doc 08 "Plans and feature gating",
 * docs/27-api-membership.md). It asks {@link EntitlementService#require}, which answers 403 {@code PLAN_FEATURE_NOT_INCLUDED}
 * when the plan lacks the feature (and does nothing while {@code kursbul.membership.enforce} is off). Every stats and export
 * service calls it first, so no endpoint can forget it.
 * <p>The basic stats (overview, applications, who applies) belong to every plan. The funnel needs {@code STATS_FUNNEL}, the demand
 * insights {@code STATS_DEMAND_INSIGHTS}, the Excel exports {@code EXPORT_EXCEL} and the PDF summary {@code REPORT_PDF}.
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
        /** The Excel exports (doc 24): applicant list and raw stats. */
        EXPORTS,
        /** The PDF summary report (doc 24), also the one the monthly email carries. */
        REPORT_PDF
    }

    private final EntitlementService entitlements;

    public StatsEntitlements(EntitlementService entitlements) {
        this.entitlements = entitlements;
    }

    /** Whether the plan shows page views (STATS_FUNNEL); basic stats leave them out otherwise. Every plan has them while enforce is off. */
    public boolean showsViews(UUID providerId) {
        return entitlements.check(providerId, FeatureKey.STATS_FUNNEL);
    }

    public void requireStats(UUID providerId, StatsFeature feature) {
        switch (feature) {
            case FUNNEL -> entitlements.require(providerId, FeatureKey.STATS_FUNNEL);
            case DEMAND_INSIGHTS -> entitlements.require(providerId, FeatureKey.STATS_DEMAND_INSIGHTS);
            case EXPORTS -> entitlements.require(providerId, FeatureKey.EXPORT_EXCEL);
            case REPORT_PDF -> entitlements.require(providerId, FeatureKey.REPORT_PDF);
            default -> {
                // Overview, applications and who-applies are basic stats: every plan has them.
            }
        }
    }
}
