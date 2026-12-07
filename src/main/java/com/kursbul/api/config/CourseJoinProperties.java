package com.kursbul.api.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Course join codes and pending joins ({@code kursbul.course-joins.*}, doc 31). The expiry job runs only when
 * {@code kursbul.stats.jobs-enabled=true} (profile prod), like the other scheduled jobs.
 *
 * @param pendingTtl       an unanswered PENDING join becomes EXPIRED after this long (default 30 days, decision Q-M)
 * @param maxCodeValidity  the furthest ahead a code's end date may be set (default 180 days)
 * @param expiryBatchSize  joins expired per run of the job step (the job repeats until fewer are left)
 * @param expiryCron       Spring cron (seconds first), Europe/Istanbul (default 04:45 every night)
 */
@ConfigurationProperties("kursbul.course-joins")
public record CourseJoinProperties(
        @DefaultValue("30d") Duration pendingTtl,
        @DefaultValue("180d") Duration maxCodeValidity,
        @DefaultValue("500") int expiryBatchSize,
        @DefaultValue("0 45 4 * * *") String expiryCron) {
}
