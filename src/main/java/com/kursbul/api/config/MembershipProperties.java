package com.kursbul.api.config;

import java.time.Period;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the provider membership ({@code kursbul.membership.*}, docs/27-api-membership.md).
 *
 * @param enforce    off (the default, env {@code MEMBERSHIP_ENFORCE}): every provider has the PRO entitlements and the
 *                   publishing gate is open. On: the rules of doc 27 apply. Stays off until launch.
 * @param freePeriod the free period after a provider is created (doc 09 Q56), an ISO-8601 period, default {@code P1M}
 */
@ConfigurationProperties("kursbul.membership")
public record MembershipProperties(@DefaultValue("false") boolean enforce, @DefaultValue("P1M") Period freePeriod) {

    public MembershipProperties {
        if (freePeriod == null || freePeriod.isNegative() || freePeriod.isZero()) {
            throw new IllegalArgumentException("kursbul.membership.free-period must be a positive period such as P1M");
        }
    }
}
