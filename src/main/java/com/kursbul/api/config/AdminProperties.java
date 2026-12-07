package com.kursbul.api.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the admin side ({@code kursbul.admin.*}, docs 13 and 23).
 *
 * @param require2fa             an admin needs two-factor sign-in switched on to call {@code /api/v1/admin/**} (403 {@code ADMIN_2FA_REQUIRED}
 *                               otherwise). Default true; only tests turn it off. Env var {@code ADMIN_REQUIRE_2FA}.
 * @param twoFactorChallengeTtl  how long the challenge token of a sign-in waiting for the code is valid
 */
@ConfigurationProperties("kursbul.admin")
public record AdminProperties(
        @DefaultValue("true") boolean require2fa,
        @DefaultValue("5m") Duration twoFactorChallengeTtl) {
}
