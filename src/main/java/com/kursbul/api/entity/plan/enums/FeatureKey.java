package com.kursbul.api.entity.plan.enums;

/**
 * The switches and limits a plan can hold (doc 12 section 12, doc 27). {@code MAX_*} keys are limits (null = unlimited),
 * the others are on / off. {@code FEATURED_PLACEMENT} exists as a key but nothing uses it yet.
 */
public enum FeatureKey {
    MAX_COURSES,
    MAX_MANAGERS,
    MAX_LOCATIONS,
    STATS_FUNNEL,
    STATS_DEMAND_INSIGHTS,
    EXPORT_EXCEL,
    REPORT_PDF,
    COURSE_SPACE_EVENTS,
    CHAT,
    FEATURED_PLACEMENT;

    /** A numeric limit (the others are on / off). */
    public boolean isLimit() {
        return name().startsWith("MAX_");
    }
}
