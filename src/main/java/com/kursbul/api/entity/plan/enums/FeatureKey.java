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
    FEATURED_PLACEMENT,
    /** Student management (doc 30): the student list and the enrolments. Writes are gated; reads stay open after a downgrade. */
    STUDENT_MANAGEMENT,
    /** Attendance, Yoklama (doc 32): creating, correcting and deleting a yoklama. Reads and the Excel export (EXPORT_EXCEL) stay open after a downgrade. */
    ATTENDANCE,
    /** Dues, Aidat takibi (doc 33): recording, correcting and cancelling a dues record. Reads and the Excel export (EXPORT_EXCEL) stay open after a downgrade. */
    DUES,
    /** Equipment, Malzeme takibi (doc 34): creating, changing and deleting types, stock changes, giving out, taking back and the upload. Reads, the templates and the Excel export (EXPORT_EXCEL) stay open after a downgrade. */
    EQUIPMENT;

    /** A numeric limit (the others are on / off). */
    public boolean isLimit() {
        return name().startsWith("MAX_");
    }
}
