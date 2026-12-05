package com.kursbul.api.job;

import com.kursbul.api.service.tracking.DemandAggregationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The nightly schedule of {@link DemandAggregationService#runNightly()}. Only exists when
 * {@code kursbul.stats.jobs-enabled=true}; tests call the service directly. The time zone is Europe/Istanbul.
 * Safe to run on several instances at once: the aggregation is idempotent and the delete is a plain cutoff.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class NightlyStatsJob {

    private static final Logger log = LoggerFactory.getLogger(NightlyStatsJob.class);

    private final DemandAggregationService aggregation;

    public NightlyStatsJob(DemandAggregationService aggregation) {
        this.aggregation = aggregation;
    }

    @Scheduled(cron = "${kursbul.stats.aggregation-cron:0 30 3 * * *}", zone = "Europe/Istanbul")
    public void run() {
        try {
            aggregation.runNightly();
        } catch (RuntimeException e) {
            // Type only: database messages can hold row values.
            log.error("Nightly stats job failed: {}", e.getClass().getSimpleName());
        }
    }
}
