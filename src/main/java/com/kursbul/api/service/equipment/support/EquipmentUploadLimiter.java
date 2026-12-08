package com.kursbul.api.service.equipment.support;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.security.ratelimit.RateLimiter;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** The upload check of a kurum: {@code kursbul.rate-limit.equipment-uploads-per-provider-per-hour} (default 30 an hour for the whole provider). */
@Component
public class EquipmentUploadLimiter {

    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public EquipmentUploadLimiter(RateLimiter limiter, RateLimitProperties limits) {
        this.limiter = limiter;
        this.limits = limits;
    }

    /** Counts one upload of the provider; 429 when the hour's budget is used up. */
    public void check(UUID providerId) {
        limiter.check("equipment-upload-provider", providerId.toString(), limits.equipmentUploadsPerProviderPerHour(), Duration.ofHours(1));
    }
}
