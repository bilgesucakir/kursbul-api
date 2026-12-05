package com.kursbul.api.service.stats;

import com.kursbul.api.dto.stats.FunnelResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import java.time.LocalDate;
import java.util.UUID;

/** The visibility funnel: impressions, page views, contact taps, apply starts, applications, with rates and the previous period (doc 10, doc 22). */
public interface FunnelStatsService {

    /** How the series is cut: calendar weeks (Monday) or calendar months. */
    enum Granularity {
        WEEK("week"),
        MONTH("month");

        public final String sql;

        Granularity(String sql) {
            this.sql = sql;
        }
    }

    FunnelResponse funnel(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter, Granularity granularity);
}
