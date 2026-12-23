package com.kursbul.api.membership;

import com.jayway.jsonpath.JsonPath;
import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.AppleTestPki;
import com.kursbul.api.support.MembershipTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * App Store Server Notifications V2 (docs/27): signed with our own test PKI, never with Apple's keys. The endpoint needs no
 * token. Covers the happy paths, idempotency, bad signatures, the bundle id and the environment, unknown products and types,
 * stale events, and what the public sees when the membership ends (the rules are ON in this context).
 */
class AppleNotificationTest extends MembershipTestBase {

    private static final String PRO = "test.pro.monthly";
    private static final String STARTER = "test.starter.monthly";

    private Instant in(int days) {
        return Instant.now().plus(Duration.ofDays(days));
    }

    private Map<String, Object> renewal(String originalId, int autoRenewStatus) {
        return Map.of("originalTransactionId", originalId, "autoRenewStatus", autoRenewStatus, "bundleId", BUNDLE, "environment", "Sandbox",
                "signedDate", Instant.now().toEpochMilli());
    }

    private String rowStatus(String originalId) {
        return jdbc.queryForObject("select status from provider_membership where store_original_transaction_id = ?", String.class, originalId);
    }

    private Instant rowExpires(String originalId) {
        return jdbc.queryForObject("select expires_at from provider_membership where store_original_transaction_id = ?", java.sql.Timestamp.class, originalId).toInstant();
    }

    private String subscribe(String providerId, String originalId, String product, Instant expires) throws Exception {
        String uuid = UUID.randomUUID().toString();
        MvcResult r = postNotification(notification("SUBSCRIBED", "INITIAL_BUY", uuid, tx(providerId, originalId, product, expires), renewal(originalId, 1), Instant.now()));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return uuid;
    }

    // ---------------------------------------------------------------- the happy paths

    @Test
    void aVerifiedSubscribedNotificationMakesTheMembershipActive() throws Exception {
        Org org = org();
        endFreeMonth(org.providerId());
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("NONE");

        String id = newOriginalId();
        subscribe(org.providerId(), id, PRO, in(30));

        assertThat(rowStatus(id)).isEqualTo("ACTIVE");
        String json = membership(org.owner(), org.providerId());
        assertThat(read(json, "$.state")).isEqualTo("ACTIVE");
        assertThat(read(json, "$.planCode")).isEqualTo("PRO");
        assertThat(read(json, "$.source")).isEqualTo("APP_STORE");
        assertThat(read(json, "$.autoRenew")).isEqualTo("true");
        // The notification alone never names the payer.
        assertThat(read(json, "$.purchasedByYou")).isEqualTo("false");
        assertThat(jdbc.queryForObject("select purchased_by_account_id from provider_membership where store_original_transaction_id = ?", String.class, id)).isNull();
    }

    @Test
    void aRenewalMovesTheEndDateAndAutoRenewCanBeSwitchedOff() throws Exception {
        Org org = org();
        String id = newOriginalId();
        subscribe(org.providerId(), id, STARTER, in(10));
        Instant before = rowExpires(id);
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("STARTER");

        Instant later = in(40);
        assertThat(postNotification(notification("DID_RENEW", null, tx(org.providerId(), id, STARTER, later), renewal(id, 1))).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowExpires(id)).isAfter(before);
        assertThat(rowExpires(id).toEpochMilli()).isEqualTo(later.toEpochMilli());

        assertThat(postNotification(notification("DID_CHANGE_RENEWAL_STATUS", "AUTO_RENEW_DISABLED", tx(org.providerId(), id, STARTER, later), renewal(id, 0)))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select auto_renew from provider_membership where store_original_transaction_id = ?", Boolean.class, id)).isFalse();
        assertThat(rowStatus(id)).isEqualTo("ACTIVE");
    }

    private String resultOf(String notificationUuid) {
        return jdbc.queryForObject("select result from store_notification where notification_uuid = ?", String.class, notificationUuid);
    }

    @Test
    void anUpgradeIsImmediateAndADowngradeWaitsForTheRenewal() throws Exception {
        Org org = org();
        String id = newOriginalId();
        subscribe(org.providerId(), id, STARTER, in(20));
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("STARTER");

        // Upgrade (Starter to Pro in one subscription group): the same original transaction, the new product, applied at once.
        String up = UUID.randomUUID().toString();
        assertThat(postNotification(notification("DID_CHANGE_RENEWAL_PREF", "UPGRADE", up, tx(org.providerId(), id, PRO, in(30)), renewal(id, 1), Instant.now()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(resultOf(up)).isEqualTo("APPLIED");
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("PRO");
        assertThat(rowExpires(id).toEpochMilli() / 86_400_000L).isEqualTo(in(30).toEpochMilli() / 86_400_000L);

        // Downgrade: noted, nothing changes until the renewal.
        String down = UUID.randomUUID().toString();
        assertThat(postNotification(notification("DID_CHANGE_RENEWAL_PREF", "DOWNGRADE", down, tx(org.providerId(), id, PRO, in(30)), renewal(id, 1), Instant.now()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(resultOf(down)).isEqualTo("NOTED_RENEWAL_PREF");
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("PRO");

        // The renewal carries the cheaper product: now the plan changes.
        assertThat(postNotification(notification("DID_RENEW", null, tx(org.providerId(), id, STARTER, in(60)), renewal(id, 1))).getResponse().getStatus()).isEqualTo(200);
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("STARTER");
    }

    @Test
    void aSecondPurchaseWhileAnotherMembershipRunsIsRecordedAndNeverApplied() throws Exception {
        Org org = org();
        String first = newOriginalId();
        subscribe(org.providerId(), first, PRO, in(30));
        String second = newOriginalId();
        String uuid = subscribe(org.providerId(), second, STARTER, in(30));
        assertThat(resultOf(uuid)).isEqualTo("IGNORED_OTHER_MEMBERSHIP_ACTIVE");
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, second)).isZero();
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("PRO");
    }

    @Test
    void aStarterMembershipCanBeBoughtByAClub() throws Exception {
        Org org = org(); // a CLUB: the provider type plays no role
        subscribe(org.providerId(), newOriginalId(), STARTER, in(30));
        assertThat(read(membership(org.owner(), org.providerId()), "$.planCode")).isEqualTo("STARTER");
    }

    @Test
    void aFailedRenewalWithGraceKeepsAccessAndTheGraceEndsInExpired() throws Exception {
        Org org = org();
        endFreeMonth(org.providerId());
        String id = newOriginalId();
        subscribe(org.providerId(), id, PRO, in(1));
        Map<String, Object> grace = new java.util.LinkedHashMap<>(renewal(id, 1));
        grace.put("gracePeriodExpiresDate", in(6).toEpochMilli());
        assertThat(postNotification(notification("DID_FAIL_TO_RENEW", "GRACE_PERIOD", tx(org.providerId(), id, PRO, in(1)), grace)).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("GRACE");
        String json = membership(org.owner(), org.providerId());
        assertThat(read(json, "$.state")).isEqualTo("GRACE");

        assertThat(postNotification(notification("GRACE_PERIOD_EXPIRED", null, tx(org.providerId(), id, PRO, in(1)), null)).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("EXPIRED");
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("NONE");
    }

    @Test
    void aFailedRenewalWithoutGraceEndsTheAccess() throws Exception {
        Org org = org();
        String id = newOriginalId();
        subscribe(org.providerId(), id, PRO, in(1));
        assertThat(postNotification(notification("DID_FAIL_TO_RENEW", null, tx(org.providerId(), id, PRO, in(1)), renewal(id, 1))).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("EXPIRED");
    }

    @Test
    void refundAndRevokeEndTheMembership() throws Exception {
        Org a = org();
        Org b = org();
        String idA = newOriginalId();
        String idB = newOriginalId();
        subscribe(a.providerId(), idA, PRO, in(30));
        subscribe(b.providerId(), idB, PRO, in(30));
        assertThat(postNotification(notification("REFUND", null, tx(a.providerId(), idA, PRO, in(30)), null)).getResponse().getStatus()).isEqualTo(200);
        assertThat(postNotification(notification("REVOKE", null, tx(b.providerId(), idB, PRO, in(30)), null)).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(idA)).isEqualTo("REVOKED");
        assertThat(rowStatus(idB)).isEqualTo("REVOKED");
    }

    // ---------------------------------------------------------------- what the public sees

    @Test
    void whenTheMembershipExpiresTheCoursesLeaveThePublicSearchAndComeBackOnRenewal() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String tag = newTag();
        String courseId = publish(org.owner(), org.providerId(), courseBody("ART", tag + " Resim"));
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).hasSize(1);

        endFreeMonth(org.providerId()); // the free month is over, nothing bought
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).isEmpty();
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(404);
        assertThat(status("/api/v1/providers/" + org.providerId() + "/public")).isEqualTo(404);

        String id = newOriginalId();
        subscribe(org.providerId(), id, PRO, in(30));
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).hasSize(1);
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(200);

        assertThat(postNotification(notification("EXPIRED", "VOLUNTARY", tx(org.providerId(), id, PRO, in(30)), null)).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("EXPIRED");
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).isEmpty();
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(404);
        // The data is kept: the course is still there for the owner, and it is public again after a new purchase.
        assertThat(jdbc.queryForObject("select status from course where id = ?::uuid", String.class, courseId)).isEqualTo("PUBLISHED");
        // A new subscription period of the same subscription (renewal after a lapse) makes it public again.
        assertThat(postNotification(notification("DID_RENEW", "BILLING_RECOVERY", tx(org.providerId(), id, PRO, in(60)), renewal(id, 1))).getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("ACTIVE");
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).hasSize(1);
    }

    @Test
    void applicationsToACourseOfAProviderWithoutMembershipAreRefused() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String courseId = course(org, "ART", b -> {
            b.put("ageMin", 3);
            b.put("ageMax", 90);
        });
        Login applicant = plainUser();
        submit(applicant, adultBody(courseId, "Ada", "Test")); // fine while the free month runs
        endFreeMonth(org.providerId());
        Login other = plainUser();
        assertThat(refused(other, adultBody(courseId, "Bob", "Test"), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- idempotency and rejection

    @Test
    void theSameNotificationUuidIsProcessedOnce() throws Exception {
        Org org = org();
        String id = newOriginalId();
        String uuid = subscribe(org.providerId(), id, PRO, in(30));
        assertThat(postNotification(notification("EXPIRED", null, UUID.randomUUID().toString(), tx(org.providerId(), id, PRO, in(30)), null, Instant.now()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("EXPIRED");

        // Apple sends the first one again: it must not bring the membership back.
        assertThat(postNotification(notification("SUBSCRIBED", "INITIAL_BUY", uuid, tx(org.providerId(), id, PRO, in(30)), renewal(id, 1), Instant.now()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("select count(*) from store_notification where notification_uuid = ?", Integer.class, uuid)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select result from store_notification where notification_uuid = ?", String.class, uuid)).isEqualTo("APPLIED");
    }

    @Test
    void aBadSignatureIs400AndNothingIsStored() throws Exception {
        Org org = org();
        String id = newOriginalId();
        String good = notification("SUBSCRIBED", null, UUID.randomUUID().toString(), tx(org.providerId(), id, PRO, in(30)), null, Instant.now());
        String[] parts = good.split("\\.");
        String other = signedTx(Map.of("notificationType", "REFUND", "signedDate", Instant.now().toEpochMilli())).split("\\.")[1];
        for (String bad : new String[] {parts[0] + "." + other + "." + parts[2], "garbage", "a.b.c"}) {
            MvcResult r = postNotification(bad);
            assertThat(r.getResponse().getStatus()).as(bad).isEqualTo(400);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_SIGNED_DATA");
        }
        // A chain of another root.
        AppleTestPki foreign = new AppleTestPki(Instant.now().minusSeconds(3600), Instant.now().plusSeconds(3600));
        String forged = foreign.sign(Map.of("notificationType", "SUBSCRIBED", "notificationUUID", UUID.randomUUID().toString(),
                "signedDate", Instant.now().toEpochMilli(), "data", Map.of("bundleId", BUNDLE, "environment", "Sandbox")));
        assertThat(postNotification(forged).getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, id)).isZero();
        // An empty or missing body is a 400 as well.
        assertThat(mvc.perform(postJson("/api/v1/store/apple/notifications", "{}")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void aNotificationForAnotherAppOrEnvironmentIsRejectedAndNotStored() throws Exception {
        Org org = org();
        String id = newOriginalId();
        String uuid = UUID.randomUUID().toString();

        Map<String, Object> wrongBundle = tx(org.providerId(), id, PRO, in(30));
        wrongBundle.put("bundleId", "com.someone.else");
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("bundleId", "com.someone.else");
        data.put("environment", "Sandbox");
        data.put("signedTransactionInfo", signedTx(wrongBundle));
        String foreignApp = signedTx(Map.of("notificationType", "SUBSCRIBED", "notificationUUID", uuid, "signedDate", Instant.now().toEpochMilli(), "data", data));
        MvcResult r = postNotification(foreignApp);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("BUNDLE_ID_MISMATCH");

        Map<String, Object> xcode = tx(org.providerId(), id, PRO, in(30));
        xcode.put("environment", "Xcode");
        Map<String, Object> data2 = new java.util.LinkedHashMap<>();
        data2.put("bundleId", BUNDLE);
        data2.put("environment", "Xcode");
        data2.put("signedTransactionInfo", signedTx(xcode));
        String badEnv = signedTx(Map.of("notificationType", "SUBSCRIBED", "notificationUUID", uuid, "signedDate", Instant.now().toEpochMilli(), "data", data2));
        MvcResult r2 = postNotification(badEnv);
        assertThat(r2.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(r2.getResponse().getContentAsString(), "$.code")).isEqualTo("ENVIRONMENT_NOT_ALLOWED");

        assertThat(jdbc.queryForObject("select count(*) from store_notification where notification_uuid = ?", Integer.class, uuid)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, id)).isZero();
    }

    @Test
    void anUnknownProductAnUnknownTypeAndAnUnknownProviderAreAnsweredWith200AndIgnored() throws Exception {
        Org org = org();
        String unknownProduct = newOriginalId();
        String uuid1 = UUID.randomUUID().toString();
        assertThat(postNotification(notification("SUBSCRIBED", null, uuid1, tx(org.providerId(), unknownProduct, "some.other.product", in(30)), null, Instant.now()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, unknownProduct)).isZero();
        assertThat(jdbc.queryForObject("select result from store_notification where notification_uuid = ?", String.class, uuid1)).isEqualTo("IGNORED_NO_PROVIDER_OR_PRODUCT");

        String uuid2 = UUID.randomUUID().toString();
        assertThat(postNotification(notification("PRICE_INCREASE", "ACCEPTED", uuid2, tx(org.providerId(), newOriginalId(), PRO, in(30)), null, Instant.now()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select result from store_notification where notification_uuid = ?", String.class, uuid2)).isEqualTo("IGNORED_TYPE");

        String noProvider = newOriginalId();
        assertThat(postNotification(notification("SUBSCRIBED", null, tx(UUID.randomUUID().toString(), noProvider, PRO, in(30)), null)).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, noProvider)).isZero();

        // A renewal of a transaction we never saw and that names no provider.
        assertThat(postNotification(notification("EXPIRED", null, tx(org.providerId(), newOriginalId(), PRO, in(30)), null)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void anOlderEventDoesNotUndoANewerOne() throws Exception {
        Org org = org();
        String id = newOriginalId();
        Instant now = Instant.now();
        assertThat(postNotification(notification("SUBSCRIBED", null, UUID.randomUUID().toString(), tx(org.providerId(), id, PRO, in(30)), null, now))
                .getResponse().getStatus()).isEqualTo(200);
        // An EXPIRED event that Apple signed an hour earlier arrives late.
        assertThat(postNotification(notification("EXPIRED", null, UUID.randomUUID().toString(), tx(org.providerId(), id, PRO, in(30)), null, now.minus(Duration.ofHours(1))))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(rowStatus(id)).isEqualTo("ACTIVE");
    }

    @Test
    void theEndpointNeedsNoTokenAndAGarbageTokenIsIgnoredOnIt() throws Exception {
        assertThat(mvc.perform(postJson("/api/v1/store/apple/notifications", "{\"signedPayload\":\"x.y.z\"}")
                .header("Authorization", "Bearer not-a-token")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    /** The free month is Apple's free trial of the plan bought (owner 2026-12-23): Başlangıç in its free month, then the first paid month. */
    @Test
    void aFreeTrialIsTheFreeMonthOfItsPlanAndEndsAtTheFirstPaidRenewal() throws Exception {
        Org org = org();
        String id = newOriginalId();
        Map<String, Object> trial = tx(org.providerId(), id, STARTER, in(30));
        trial.put("offerType", 1);
        trial.put("offerDiscountType", "FREE_TRIAL");
        trial.put("price", 0);
        assertThat(postNotification(notification("SUBSCRIBED", "INITIAL_BUY", trial, renewal(id, 1))).getResponse().getStatus()).isEqualTo(200);
        String json = membership(org.owner(), org.providerId());
        assertThat(read(json, "$.state")).isEqualTo("ACTIVE");
        assertThat(read(json, "$.planCode")).isEqualTo("STARTER");
        assertThat(JsonPath.<Boolean>read(json, "$.freeTrial")).isTrue();

        // The first paid month: a renewal without an offer.
        Map<String, Object> paid = tx(org.providerId(), id, STARTER, in(60));
        paid.put("price", 250000);
        assertThat(postNotification(notification("DID_RENEW", null, paid, renewal(id, 1))).getResponse().getStatus()).isEqualTo(200);
        json = membership(org.owner(), org.providerId());
        assertThat(read(json, "$.planCode")).isEqualTo("STARTER");
        assertThat(JsonPath.<Boolean>read(json, "$.freeTrial")).isFalse();

        // An older payload without offerDiscountType: offerType 1 at price 0 is the free trial too.
        Org pro = org();
        String proId = newOriginalId();
        Map<String, Object> oldTrial = tx(pro.providerId(), proId, "test.pro.monthly", in(30));
        oldTrial.put("offerType", 1);
        oldTrial.put("price", 0);
        assertThat(postNotification(notification("SUBSCRIBED", "INITIAL_BUY", oldTrial, renewal(proId, 1))).getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(membership(pro.owner(), pro.providerId()), "$.freeTrial")).isTrue();
    }
}
