package com.kursbul.api.job;

import com.kursbul.api.service.retention.RetentionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The nightly schedule of {@link RetentionService#run()}: 04:15 Europe/Istanbul ({@code kursbul.retention.cron}). Only exists
 * when {@code kursbul.stats.jobs-enabled=true}, like the other scheduled jobs (that one switch also turns scheduling on);
 * tests call the service directly. Safe on several instances at once: the deletes are plain cutoffs.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final RetentionService service;

    public RetentionJob(RetentionService service) {
        this.service = service;
    }

    @Scheduled(cron = "${kursbul.retention.cron:0 15 4 * * *}", zone = "Europe/Istanbul")
    public void run() {
        try {
            service.run();
        } catch (RuntimeException e) {
            // Type only: database messages can hold row values.
            log.error("Retention job failed: {}", e.getClass().getSimpleName());
        }
    }
}
