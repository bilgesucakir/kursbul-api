package com.kursbul.api.service.tracking;

import java.time.LocalDate;

/**
 * Rolls the raw {@code search_log} up into {@code demand_daily} and deletes old raw rows (doc 12 section 13, doc 22).
 * <p><b>Idempotent:</b> a day is rebuilt, not added to: its demand_daily rows are deleted and written again from the raw
 * rows, in one transaction. Running a day twice gives the same numbers. A day with no raw rows left (deleted by the
 * retention rule) is not touched, so a late run can never wipe a finished day.
 * <p>One search with several branch ids counts once for each branch; one without a branch counts once with branch null.
 * A search without a known city cannot be placed and is left out (demand_daily.city_id is required).
 */
public interface DemandAggregationService {

    /**
     * Rebuilds demand_daily for one local day (Europe/Istanbul).
     *
     * @return the number of demand_daily rows written (0 when the day has no raw rows)
     */
    int aggregateDay(LocalDate day);

    /** Deletes the raw rows older than the retention (default 30 days). Returns how many were deleted. */
    int deleteOldSearchLog();

    /** The nightly run: the last finished days (today is still open), then the retention delete. */
    void runNightly();
}
