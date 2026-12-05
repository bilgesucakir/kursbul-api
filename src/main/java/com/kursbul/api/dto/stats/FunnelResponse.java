package com.kursbul.api.dto.stats;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The visibility funnel (doc 10 section 1) for the period and the period of the same length before it. Rates are
 * fractions with 4 decimals (0.0312 = 3.12 %), null when the step before has no count.
 */
public record FunnelResponse(PeriodResponse period, PeriodResponse previousPeriod, String granularity, Numbers total, Numbers previousTotal,
                             List<CourseFunnel> courses, List<SeriesPoint> series) {

    /**
     * @param impressions  seen in search results
     * @param pageViews    opened the course page
     * @param contactTaps  tapped call / email / website / social
     * @param applyStarts  tapped "Apply"
     * @param applications applications submitted
     */
    public record Numbers(long impressions, long pageViews, long contactTaps, long applyStarts, long applications, Rates rates) {
    }

    /**
     * @param viewRate        page views / impressions
     * @param contactRate     contact taps / page views
     * @param applyStartRate  apply starts / page views
     * @param applicationRate applications / page views (the "3 % of page views become applications" of doc 10)
     * @param submitRate      applications / apply starts
     */
    public record Rates(BigDecimal viewRate, BigDecimal contactRate, BigDecimal applyStartRate, BigDecimal applicationRate, BigDecimal submitRate) {
    }

    public record CourseFunnel(UUID courseId, String name, Numbers current, Numbers previous) {
    }

    /** One week (starting Monday) or month (starting on the 1st) of the current period; days outside the period are not counted. */
    public record SeriesPoint(LocalDate bucketStart, Numbers numbers) {
    }
}
