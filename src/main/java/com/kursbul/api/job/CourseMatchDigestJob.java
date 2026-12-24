package com.kursbul.api.job;

import com.kursbul.api.service.notification.CourseMatchDigestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The weekly schedule of {@link CourseMatchDigestService} (doc 20, owner decision 2026-12-24: weekly, not daily): Monday 10:00 Europe/Istanbul
 * ({@code kursbul.course-match.digest-cron}). Only exists when {@code kursbul.stats.jobs-enabled=true}, like the other scheduled jobs; tests call the
 * service with a fixed week. Safe on several instances and on a rerun: the {@code course_match_digest_sent} primary key lets only one run send a week.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class CourseMatchDigestJob {

    private static final Logger log = LoggerFactory.getLogger(CourseMatchDigestJob.class);

    private final CourseMatchDigestService service;

    public CourseMatchDigestJob(CourseMatchDigestService service) {
        this.service = service;
    }

    @Scheduled(cron = "${kursbul.course-match.digest-cron:0 0 10 * * MON}", zone = "Europe/Istanbul")
    public void run() {
        try {
            service.runThisWeek();
        } catch (RuntimeException e) {
            // Type only: database messages can hold row values.
            log.error("Course match digest job failed: {}", e.getClass().getSimpleName());
        }
    }
}
