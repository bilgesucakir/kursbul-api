package com.kursbul.api.membership;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.client.PlaySubscription;
import com.kursbul.api.support.FakeGooglePlay;
import com.kursbul.api.support.MembershipTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** Google Play: the owner's attach call and Real-time developer notifications (docs/27). Google itself is {@link FakeGooglePlay}. */
class GoogleStoreTest extends MembershipTestBase {

    @Autowired
    FakeGooglePlay play;

    private static Instant in(int days) {
        return Instant.now().plus(Duration.ofDays(days));
    }

    private static PlaySubscription sub(String state, String product, Instant expires, String providerId, String linked, boolean trial, boolean test) {
        return new PlaySubscription(state, product, Instant.now().minusSeconds(60), expires, !state.equals("CANCELED"), trial, providerId, linked, false, test);
    }

    private static PlaySubscription active(String product, String providerId) {
        return sub("ACTIVE", product, in(30), providerId, null, false, false);
    }

    private String token(PlaySubscription s) {
        String token = "tok" + UUID.randomUUID();
        play.purchases.put(token, s);
        return token;
    }

    private MvcResult attachGoogle(Login who, String providerId, String token) throws Exception {
        return postAs(who, "/api/v1/providers/" + providerId + "/membership/google", "{\"purchaseToken\":\"" + token + "\"}");
    }

    private String ok(MvcResult r) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private String code(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return read(r.getResponse().getContentAsString(), "$.code");
    }

    private int rtdn(String messageId, String packageName, String body) throws Exception {
        String data = Base64.getEncoder().encodeToString(("{\"version\":\"1.0\",\"packageName\":\"" + packageName + "\"," + body + "}").getBytes(StandardCharsets.UTF_8));
        return mvc.perform(postJson("/api/v1/store/google/notifications",
                "{\"message\":{\"data\":\"" + data + "\",\"messageId\":\"" + messageId + "\"},\"subscription\":\"s\"}")).andReturn().getResponse().getStatus();
    }

    /** Sends a subscription notification and returns the stored result. */
    private String notified(int type, String token) throws Exception {
        String id = UUID.randomUUID().toString();
        assertThat(rtdn(id, "com.kursbul.app", "\"subscriptionNotification\":{\"notificationType\":" + type + ",\"purchaseToken\":\"" + token + "\"}")).isEqualTo(200);
        return jdbc.queryForObject("select result from store_notification where source = 'GOOGLE_PLAY' and notification_uuid = ?", String.class, id);
    }

    private int rows(String providerId) {
        return jdbc.queryForObject("select count(*) from provider_membership where provider_id = ?::uuid", Integer.class, providerId);
    }

    @Test
    void theOwnerAttachesAPurchaseAndItIsAcknowledged() throws Exception {
        Org org = org();
        String token = token(sub("ACTIVE", "test_starter", in(30), org.providerId(), null, true, false));
        String json = ok(attachGoogle(org.owner(), org.providerId(), token));
        assertThat(read(json, "$.state")).isEqualTo("ACTIVE");
        assertThat(read(json, "$.planCode")).isEqualTo("STARTER");
        assertThat(read(json, "$.freeTrial")).isEqualTo("true");
        assertThat(read(json, "$.source")).isEqualTo("GOOGLE_PLAY");
        assertThat(read(json, "$.purchasedByYou")).isEqualTo("true");
        assertThat(play.acknowledged).contains(token);
        ok(attachGoogle(org.owner(), org.providerId(), token));
        assertThat(rows(org.providerId())).isEqualTo(1);
        // The token itself is not kept.
        assertThat(jdbc.queryForObject("select store_original_transaction_id from provider_membership where provider_id = ?::uuid", String.class, org.providerId()))
                .hasSize(64).isNotEqualTo(token);
    }

    @Test
    void anUpgradeReplacesTheRunningPurchase() throws Exception {
        Org org = org();
        String first = token(active("test_starter", org.providerId()));
        ok(attachGoogle(org.owner(), org.providerId(), first));
        String second = token(sub("ACTIVE", "test_pro", in(30), org.providerId(), first, false, false));
        assertThat(read(ok(attachGoogle(org.owner(), org.providerId(), second)), "$.planCode")).isEqualTo("PRO");
        assertThat(rows(org.providerId())).isEqualTo(1);
        // The old token ends at Google; that must not end the new one.
        play.purchases.put(first, sub("EXPIRED", "test_starter", in(-1), org.providerId(), null, false, false));
        assertThat(notified(13, first)).isEqualTo("IGNORED_UNKNOWN_TRANSACTION");
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("ACTIVE");
    }

    @Test
    void badPurchasesAreRefused() throws Exception {
        Org org = org();
        Org other = org();
        String p = org.providerId();
        assertThat(code(attachGoogle(org.owner(), p, "unknown"), 400)).isEqualTo("INVALID_PURCHASE_TOKEN");
        assertThat(code(attachGoogle(org.owner(), p, "down"), 503)).isEqualTo("STORE_UNAVAILABLE");
        assertThat(code(attachGoogle(org.owner(), p, token(active("test_pro", other.providerId()))), 400)).isEqualTo("APP_ACCOUNT_TOKEN_MISMATCH");
        assertThat(code(attachGoogle(org.owner(), p, token(active("test_pro", null))), 400)).isEqualTo("APP_ACCOUNT_TOKEN_MISMATCH");
        assertThat(code(attachGoogle(org.owner(), p, token(active("other", p))), 400)).isEqualTo("UNKNOWN_PRODUCT");
        assertThat(code(attachGoogle(org.owner(), p, token(sub("ACTIVE", "test_pro", in(30), p, null, false, true))), 400)).isEqualTo("ENVIRONMENT_NOT_ALLOWED");
        assertThat(code(attachGoogle(org.owner(), p, token(sub("PENDING", "test_pro", null, p, null, false, false))), 400)).isEqualTo("PURCHASE_NOT_ACTIVE");
        assertThat(code(attachGoogle(org.owner(), p, token(sub("ON_HOLD", "test_pro", in(5), p, null, false, false))), 400)).isEqualTo("PURCHASE_NOT_ACTIVE");
        assertThat(attachGoogle(org.staff(), p, token(active("test_pro", p))).getResponse().getStatus()).isEqualTo(403);
        assertThat(rows(p)).isZero();
    }

    @Test
    void aSecondMembershipIsRefusedAndNotAcknowledged() throws Exception {
        Org org = org();
        giveMembership(org.providerId(), "PRO", "ACTIVE", 20, null); // bought in the App Store
        String token = token(active("test_pro", org.providerId()));
        assertThat(code(attachGoogle(org.owner(), org.providerId(), token), 409)).isEqualTo("MEMBERSHIP_ALREADY_ACTIVE");
        assertThat(notified(4, token)).isEqualTo("IGNORED_OTHER_MEMBERSHIP_ACTIVE");
        assertThat(play.acknowledged).doesNotContain(token); // so Google gives the money back
    }

    @Test
    void notificationsFollowTheLifeOfASubscription() throws Exception {
        Org org = org();
        String p = org.providerId();
        String token = token(active("test_pro", p));
        // It can come before the app's call: the membership runs, the payer is set later.
        assertThat(notified(4, token)).isEqualTo("APPLIED");
        assertThat(play.acknowledged).contains(token);
        assertThat(read(membership(org.owner(), p), "$.purchasedByYou")).isEqualTo("false");
        assertThat(read(ok(attachGoogle(org.owner(), p, token)), "$.purchasedByYou")).isEqualTo("true");

        play.purchases.put(token, sub("CANCELED", "test_pro", in(10), p, null, false, false));
        assertThat(notified(3, token)).isEqualTo("APPLIED");
        assertThat(stateOf(org.owner(), p)).isEqualTo("ACTIVE");
        assertThat(read(membership(org.owner(), p), "$.autoRenew")).isEqualTo("false");

        play.purchases.put(token, sub("IN_GRACE_PERIOD", "test_pro", in(3), p, null, false, false));
        notified(6, token);
        assertThat(stateOf(org.owner(), p)).isEqualTo("GRACE");

        play.purchases.put(token, sub("ON_HOLD", "test_pro", in(-1), p, null, false, false));
        notified(5, token);
        assertThat(stateOf(org.owner(), p)).isEqualTo("NONE");

        play.purchases.put(token, active("test_pro", p));
        notified(1, token);
        assertThat(stateOf(org.owner(), p)).isEqualTo("ACTIVE");

        play.purchases.put(token, sub("EXPIRED", "test_pro", in(-1), p, null, false, false));
        notified(12, token);
        assertThat(jdbc.queryForObject("select status from provider_membership where provider_id = ?::uuid", String.class, p)).isEqualTo("REVOKED");
        assertThat(rows(p)).isEqualTo(1);
    }

    @Test
    void notificationsAreCheckedAndHandledOnce() throws Exception {
        String test = "\"testNotification\":{\"version\":\"1.0\"}";
        String id = UUID.randomUUID().toString();
        assertThat(rtdn(id, "com.kursbul.app", test)).isEqualTo(200);
        assertThat(rtdn(id, "com.kursbul.app", test)).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from store_notification where notification_uuid = ?", Integer.class, id)).isEqualTo(1);
        assertThat(rtdn(UUID.randomUUID().toString(), "com.other", test)).isEqualTo(400);
        // Google is down: not stored, 503, so Pub/Sub sends it again.
        String later = UUID.randomUUID().toString();
        assertThat(rtdn(later, "com.kursbul.app", "\"subscriptionNotification\":{\"notificationType\":2,\"purchaseToken\":\"down\"}")).isEqualTo(503);
        assertThat(jdbc.queryForObject("select count(*) from store_notification where notification_uuid = ?", Integer.class, later)).isZero();
    }
}
