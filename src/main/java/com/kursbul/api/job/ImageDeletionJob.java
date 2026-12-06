package com.kursbul.api.job;

import com.kursbul.api.service.image.ImageDeletionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the files of deleted pictures from the image storage every ten minutes ({@code kursbul.images.deletion-cron}).
 * Only exists when {@code kursbul.stats.jobs-enabled=true}, like the other scheduled jobs; tests call the service directly.
 * Safe on several instances at once.
 */
@Component
@ConditionalOnProperty(prefix = "kursbul.stats", name = "jobs-enabled", havingValue = "true")
public class ImageDeletionJob {

    private static final Logger log = LoggerFactory.getLogger(ImageDeletionJob.class);

    private final ImageDeletionService service;

    public ImageDeletionJob(ImageDeletionService service) {
        this.service = service;
    }

    @Scheduled(cron = "${kursbul.images.deletion-cron:0 */10 * * * *}", zone = "Europe/Istanbul")
    public void run() {
        try {
            service.run();
        } catch (RuntimeException e) {
            // Type only: messages can hold keys or row values.
            log.error("Image deletion job failed: {}", e.getClass().getSimpleName());
        }
    }
}
