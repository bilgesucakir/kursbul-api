package com.kursbul.api.job;

import com.kursbul.api.service.export.MonthlySummaryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The monthly schedule of {@link MonthlySummaryService#runForPreviousMonth()}: 06:00 on the 1st, Europe/Istanbul
 * ({@code kursbul.stats.monthly-summary-cron}). Only exists when {@code kursbul.stats.jobs-enabled=true}, like the nightly
 * stats job; tests call the service directly. Safe on several instances: the {@code monthly_summary_sent} primary key
 * lets only one of them send a given provider and month.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class MonthlySummaryJob {

    private static final Logger log = LoggerFactory.getLogger(MonthlySummaryJob.class);

    private final MonthlySummaryService service;

    public MonthlySummaryJob(MonthlySummaryService service) {
        this.service = service;
    }

    @Scheduled(cron = "${kursbul.stats.monthly-summary-cron:0 0 6 1 * *}", zone = "Europe/Istanbul")
    public void run() {
        try {
            service.runForPreviousMonth();
        } catch (RuntimeException e) {
            // Type only: database messages can hold row values.
            log.error("Monthly summary job failed: {}", e.getClass().getSimpleName());
        }
    }
}
