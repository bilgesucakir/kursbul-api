package com.kursbul.api.job;

import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.service.coursejoin.CourseJoinExpiryService;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The nightly schedule of {@link CourseJoinExpiryService} (doc 31): 04:45 Europe/Istanbul ({@code kursbul.course-joins.expiry-cron}). Only
 * exists when {@code kursbul.stats.jobs-enabled=true}, like the other scheduled jobs; tests call the service directly. Codes past their end date
 * need no job: they stop working at once because the end date is checked on every lookup.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class CourseJoinExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(CourseJoinExpiryJob.class);

    private final CourseJoinExpiryService service;
    private final CourseJoinProperties props;
    private final Clock clock;

    public CourseJoinExpiryJob(CourseJoinExpiryService service, CourseJoinProperties props, Clock clock) {
        this.service = service;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(cron = "${kursbul.course-joins.expiry-cron:0 45 4 * * *}", zone = "Europe/Istanbul")
    public void run() {
        try {
            int expired = 0;
            int n;
            do {
                n = service.expireDue(clock.instant());
                expired += n;
            } while (n >= props.expiryBatchSize());
            int deleted = service.deleteOldEnded(clock.instant());
            log.info("Course join clean-up: {} expired, {} old ended joins deleted", expired, deleted);
        } catch (RuntimeException e) {
            // Type only: database messages can hold row values.
            log.error("Course join job failed: {}", e.getClass().getSimpleName());
        }
    }
}
