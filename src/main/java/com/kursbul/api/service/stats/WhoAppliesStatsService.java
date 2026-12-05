package com.kursbul.api.service.stats;

import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.WhoAppliesResponse;
import com.kursbul.api.util.stats.StatsPrivacy;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Who applies (doc 10 sections 1 and 3, doc 22): age bands for the courses that are not Eğitim, grades for Eğitim, the
 * gender split for sports and the number of applicants with support needs. Aggregate only: the rows are read, counted in
 * memory and dropped; no name, id or birth date leaves this class. The minimum group size is applied by
 * {@link StatsPrivacy}.
 */
public interface WhoAppliesStatsService {

    WhoAppliesResponse whoApplies(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter);
}
