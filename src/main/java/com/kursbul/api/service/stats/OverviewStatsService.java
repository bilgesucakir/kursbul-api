package com.kursbul.api.service.stats;

import com.kursbul.api.dto.stats.OverviewResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import java.time.LocalDate;
import java.util.UUID;

/** The course overview table of the dashboard (doc 10 section 1, doc 22). All numbers come from a handful of grouped queries, never one per course. */
public interface OverviewStatsService {

    OverviewResponse overview(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter);
}
