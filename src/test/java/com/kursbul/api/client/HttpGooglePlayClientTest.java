package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class HttpGooglePlayClientTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void readsAFreeMonth() {
        PlaySubscription s = HttpGooglePlayClient.parse(json.readTree("""
                {"kind":"androidpublisher#subscriptionPurchaseV2","startTime":"2026-12-25T09:00:00.123Z","subscriptionState":"SUBSCRIPTION_STATE_ACTIVE",
                 "acknowledgementState":"ACKNOWLEDGEMENT_STATE_PENDING","testPurchase":{},
                 "externalAccountIdentifiers":{"obfuscatedExternalAccountId":"p1"},
                 "lineItems":[{"productId":"kursbul_pro","expiryTime":"2027-01-25T09:00:00Z","autoRenewingPlan":{"autoRenewEnabled":true},"offerPhase":{"freeTrial":{}}}]}
                """)).orElseThrow();
        assertThat(s).isEqualTo(new PlaySubscription("ACTIVE", "kursbul_pro", Instant.parse("2026-12-25T09:00:00.123Z"), Instant.parse("2027-01-25T09:00:00Z"),
                true, true, "p1", null, false, true));
    }

    @Test
    void aWaitingDowngradeKeepsTheRunningPlan() {
        PlaySubscription s = HttpGooglePlayClient.parse(json.readTree("""
                {"subscriptionState":"SUBSCRIPTION_STATE_ACTIVE","acknowledgementState":"ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED","linkedPurchaseToken":"old",
                 "lineItems":[{"productId":"kursbul_starter","autoRenewingPlan":{"autoRenewEnabled":true}},
                              {"productId":"kursbul_pro","expiryTime":"2027-01-25T09:00:00Z","offerPhase":{"basePrice":{}}}]}
                """)).orElseThrow();
        assertThat(s.productId()).isEqualTo("kursbul_pro");
        assertThat(s.linkedToken()).isEqualTo("old");
        assertThat(s.freeTrial()).isFalse();
        assertThat(s.acknowledged()).isTrue();
    }

    @Test
    void anAnswerWithoutItemsIsNothing() {
        assertThat(HttpGooglePlayClient.parse(json.readTree("{\"subscriptionState\":\"SUBSCRIPTION_STATE_EXPIRED\"}"))).isEmpty();
    }
}
