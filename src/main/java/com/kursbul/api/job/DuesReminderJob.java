package com.kursbul.api.job;

import com.kursbul.api.service.dues.DuesReminderRunService;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The daily schedule of {@link DuesReminderRunService} (doc 33 section 17): 09:00 Europe/Istanbul ({@code kursbul.dues.reminder-cron}). Only exists when
 * {@code kursbul.stats.jobs-enabled=true}, like the other scheduled jobs; tests call the service with a fixed day. Safe on several instances and on a
 * rerun: the {@code dues_reminder_sent} primary key lets only one run send a given reminder.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class DuesReminderJob {

    private static final Logger log = LoggerFactory.getLogger(DuesReminderJob.class);

    private final DuesReminderRunService service;
    private final Clock clock;

    public DuesReminderJob(DuesReminderRunService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(cron = "${kursbul.dues.reminder-cron:0 0 9 * * *}", zone = "Europe/Istanbul")
    public void run() {
        try {
            service.run(StatsDays.today(clock));
        } catch (RuntimeException e) {
            // Type only: database messages can hold row values.
            log.error("Dues reminder job failed: {}", e.getClass().getSimpleName());
        }
    }
}
