package com.kursbul.api.service.stats;

import com.kursbul.api.dto.stats.DemandResponse;
import com.kursbul.api.util.stats.StatsPrivacy;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Demand insights (doc 10 section 1, doc 22): what families search for in the provider's districts, from the anonymous
 * {@code demand_daily} table. The districts are those of the provider's venues and service areas. Nothing here depends on a
 * course filter. Every count goes through {@link StatsPrivacy#single} and no grand totals are returned.
 */
public interface DemandStatsService {

    DemandResponse demand(UUID providerId, LocalDate from, LocalDate to);
}
