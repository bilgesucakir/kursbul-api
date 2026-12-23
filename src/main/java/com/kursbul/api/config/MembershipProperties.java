package com.kursbul.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the provider membership ({@code kursbul.membership.*}, docs/27-api-membership.md).
 *
 * @param enforce off (the default, env {@code MEMBERSHIP_ENFORCE}): every provider has the PRO entitlements and the publishing gate is
 *                open. On: the rules of doc 27 apply. Stays off until launch. The free month is the store's free trial of the plan
 *                bought (owner 2026-12-23), so there is no free-period setting any more.
 */
@ConfigurationProperties("kursbul.membership")
public record MembershipProperties(@DefaultValue("false") boolean enforce) {
}
