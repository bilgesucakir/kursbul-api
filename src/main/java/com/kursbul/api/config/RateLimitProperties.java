package com.kursbul.api.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Rate limit settings ({@code kursbul.rate-limit.*}). In memory, per instance. See docs/13-auth.md. */
@ConfigurationProperties("kursbul.rate-limit")
public record RateLimitProperties(
        @DefaultValue("20") int loginPerIp,
        @DefaultValue("10") int loginPerAccount,
        @DefaultValue("15m") Duration loginWindow,
        @DefaultValue("30") int codeAttemptPerIp,
        @DefaultValue("10") int codeAttemptPerAccount,
        @DefaultValue("15m") Duration codeAttemptWindow,
        @DefaultValue("10") int resendPerIp,
        @DefaultValue("5") int resendPerAccount,
        @DefaultValue("1h") Duration resendWindow,
        @DefaultValue("10") int resetRequestPerIp,
        @DefaultValue("5") int resetRequestPerAccount,
        @DefaultValue("1h") Duration resetRequestWindow,
        @DefaultValue("10") int registerPerIp,
        @DefaultValue("1h") Duration registerWindow,
        @DefaultValue("120") int refreshPerIp,
        @DefaultValue("1m") Duration refreshWindow,
        @DefaultValue("3") int hashConcurrency,
        @DefaultValue("300ms") Duration hashWait,
        @DefaultValue("100000") int maxTrackedKeys,
        @DefaultValue("120") int searchPerIp,
        @DefaultValue("60") int mapPerIp,
        @DefaultValue("300") int publicReadPerIp,
        @DefaultValue("1m") Duration publicReadWindow,
        @DefaultValue("20") int applicationsPerAccountPerDay,
        @DefaultValue("60") int courseSpacePostsPerAccountPerHour,
        @DefaultValue("30") int chatMessagesPerAccountPerMinute,
        @DefaultValue("500") int chatMessagesPerAccountPerDay,
        @DefaultValue("20") int chatStartsPerAccountPerDay,
        @DefaultValue("20") int reportsPerAccountPerDay,
        @DefaultValue("60") int beaconPerIp,
        @DefaultValue("1m") Duration beaconWindow,
        @DefaultValue("120") int adminPerAccountPerMinute,
        @DefaultValue("30") int exportsPerAccountPerHour,
        @DefaultValue("5") int dataExportsPerAccountPerDay,
        @DefaultValue("120") int savedCoursesPerAccountPerMinute,
        @DefaultValue("30") int geocodePerAccountPerHour,
        @DefaultValue("60") int imageUploadsPerAccountPerHour,
        @DefaultValue("120") int storeNotificationsPerIp,
        @DefaultValue("30") int membershipPurchasesPerAccountPerHour,
        @DefaultValue("60") int joinCodePerIp,
        @DefaultValue("20") int joinCodePerAccount,
        @DefaultValue("15m") Duration joinCodeWindow,
        @DefaultValue("20") int courseJoinsPerAccountPerDay,
        @DefaultValue("30") int equipmentUploadsPerProviderPerHour,
        @DefaultValue("30") int appleCallbackPerIp,
        @DefaultValue("10m") Duration appleCallbackWindow) {
}
