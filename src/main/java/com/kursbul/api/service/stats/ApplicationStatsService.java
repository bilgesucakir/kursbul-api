package com.kursbul.api.service.stats;

import com.kursbul.api.dto.stats.ApplicationStatsResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Applications and students (doc 10 section 1, doc 22): statuses, acceptance rate, rejection reasons, response time,
 * tryouts (sports), retention and active students. Counts of applications are operational numbers of the provider's own
 * inbox (it sees every one of these applications), so the minimum group size does not apply here; it applies to the
 * demographic breakdown in {@link WhoAppliesStatsService} and to the platform-wide demand data.
 */
public interface ApplicationStatsService {

    ApplicationStatsResponse applications(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter);
}
