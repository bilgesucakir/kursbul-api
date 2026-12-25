package com.kursbul.api.client;

import java.time.Instant;

/**
 * What Google Play says about one purchase token now ({@code purchases.subscriptionsv2.get}, docs/27-api-membership.md).
 *
 * @param state         {@code ACTIVE}, {@code CANCELED} (paid until {@code expiresAt}, will not renew), {@code IN_GRACE_PERIOD}, {@code ON_HOLD},
 *                      {@code PAUSED}, {@code PENDING}, {@code EXPIRED}, ... (without Google's {@code SUBSCRIPTION_STATE_} prefix)
 * @param accountId     the obfuscated account id the app sent with the purchase: the provider id
 * @param linkedToken   the purchase token this one replaces (upgrade, downgrade or a new sign-up), or null
 * @param testPurchase  bought by a license tester, no money moved
 */
public record PlaySubscription(String state, String productId, Instant startsAt, Instant expiresAt, boolean autoRenew, boolean freeTrial,
                               String accountId, String linkedToken, boolean acknowledged, boolean testPurchase) {
}
