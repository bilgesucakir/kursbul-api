package com.kursbul.api.service.export.support;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** One limit for all exports of an account: {@code kursbul.rate-limit.exports-per-account-per-hour} (default 30 an hour). */
@Component
public class ExportLimiter {

    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public ExportLimiter(RateLimiter limiter, RateLimitProperties limits) {
        this.limiter = limiter;
        this.limits = limits;
    }

    /** Counts one export of the caller; 429 when the hour's budget is used up. */
    public void check() {
        limiter.check("export-account", Caller.accountId().toString(), limits.exportsPerAccountPerHour(), Duration.ofHours(1));
    }
}
