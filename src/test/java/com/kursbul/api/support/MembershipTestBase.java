package com.kursbul.api.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.kursbul.api.client.AppleTrustedRoot;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Base of the membership tests with the rules ON ({@code kursbul.membership.enforce=true}) and Apple configured with test
 * values. The Apple root is our own test root ({@link AppleTestPki}), so no real Apple certificate or endpoint is involved.
 * Every subclass shares one Spring context (same settings).
 */
@Import(MembershipTestBase.TestRoot.class)
@TestPropertySource(properties = {
        "kursbul.membership.enforce=true",
        "kursbul.store.apple.bundle-id=app.kursbul.test",
        "kursbul.store.apple.environments=Sandbox,Production",
        "kursbul.store.apple.products.STARTER=test.starter.monthly",
        "kursbul.store.apple.products.PRO=test.pro.monthly,test.pro.yearly",
        "kursbul.store.google.allow-test-purchases=false",
        "kursbul.store.google.products.STARTER=test_starter",
        "kursbul.store.google.products.PRO=test_pro"})
public abstract class MembershipTestBase extends ApplicationTestBase {

    public static final String BUNDLE = "app.kursbul.test";

    @TestConfiguration
    static class TestRoot {
        @Bean
        @Primary
        AppleTrustedRoot testAppleRoot() {
            return new AppleTrustedRoot(AppleTestPki.DEFAULT.root());
        }

        @Bean
        @Primary
        FakeGooglePlay fakeGooglePlay() {
            return new FakeGooglePlay();
        }
    }

    // ---------------------------------------------------------------- store payloads

    /** The claims of a signed transaction, with sensible defaults; tests change single entries. */
    protected static Map<String, Object> tx(String providerId, String originalId, String productId, Instant expires) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("originalTransactionId", originalId);
        m.put("transactionId", originalId + "-t");
        m.put("productId", productId);
        m.put("bundleId", BUNDLE);
        m.put("environment", "Sandbox");
        m.put("appAccountToken", providerId);
        m.put("type", "Auto-Renewable Subscription");
        m.put("originalPurchaseDate", Instant.now().minusSeconds(3600).toEpochMilli());
        m.put("purchaseDate", Instant.now().minusSeconds(3600).toEpochMilli());
        m.put("expiresDate", expires.toEpochMilli());
        m.put("signedDate", Instant.now().toEpochMilli());
        return m;
    }

    protected static String newOriginalId() {
        return "tx" + UUID.randomUUID().toString().replace("-", "");
    }

    protected String signedTx(Map<String, Object> claims) {
        return AppleTestPki.DEFAULT.sign(claims);
    }

    /** A signed notification. {@code transaction} and {@code renewal} (nullable) are signed too, as Apple does. */
    protected String notification(String type, String subtype, String uuid, Map<String, Object> transaction, Map<String, Object> renewal, Instant signedAt) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bundleId", BUNDLE);
        data.put("environment", "Sandbox");
        if (transaction != null) {
            data.put("signedTransactionInfo", signedTx(transaction));
        }
        if (renewal != null) {
            data.put("signedRenewalInfo", signedTx(renewal));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("notificationType", type);
        if (subtype != null) {
            m.put("subtype", subtype);
        }
        m.put("notificationUUID", uuid);
        m.put("version", "2.0");
        m.put("signedDate", signedAt.toEpochMilli());
        m.put("data", data);
        return signedTx(m);
    }

    protected String notification(String type, String subtype, Map<String, Object> transaction, Map<String, Object> renewal) {
        return notification(type, subtype, UUID.randomUUID().toString(), transaction, renewal, Instant.now());
    }

    /** POST to Apple's notification URL, without any token (it is public). */
    protected MvcResult postNotification(String signedPayload) throws Exception {
        return mvc.perform(postJson("/api/v1/store/apple/notifications", "{\"signedPayload\":\"" + signedPayload + "\"}")).andReturn();
    }

    protected int notifyStatus(String signedPayload) throws Exception {
        MvcResult r = postNotification(signedPayload);
        assertThat(r.getResponse().getContentAsString()).isNotNull();
        return r.getResponse().getStatus();
    }

    protected MvcResult attach(Login who, String providerId, String signedTransaction) throws Exception {
        return postAs(who, "/api/v1/providers/" + providerId + "/membership/apple", "{\"signedTransaction\":\"" + signedTransaction + "\"}");
    }

    // ---------------------------------------------------------------- reading and shaping state

    protected String membership(Login who, String providerId) throws Exception {
        MvcResult r = mvc.perform(authed(get("/api/v1/providers/" + providerId + "/membership"), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    protected String stateOf(Login who, String providerId) throws Exception {
        return read(membership(who, providerId), "$.state");
    }

    /**
     * The kurum is in the free month of {@code planCode} (the store's free trial, no payment yet; doc 27): an ACTIVE store row with
     * {@code free_trial}, ending in 20 days. A new kurum has no membership at all.
     */
    protected String giveTrial(String providerId, String planCode) {
        String id = giveMembership(providerId, planCode, "ACTIVE", 20, null);
        jdbc.update("update provider_membership set free_trial = true where id = ?::uuid", id);
        return id;
    }

    /** The free month ends without a purchase: the kurum's free-trial rows expire. Nothing happens to a kurum without one. */
    protected void endFreeMonth(String providerId) {
        jdbc.update("update provider_membership set status = 'EXPIRED', expires_at = now() - interval '1 minute' where provider_id = ?::uuid and free_trial",
                providerId);
    }

    /** Inserts a membership row directly (no store involved). {@code status} ACTIVE / GRACE / EXPIRED / REVOKED, ends in {@code daysLeft} days. */
    protected String giveMembership(String providerId, String planCode, String status, int daysLeft, String payerAccountId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into provider_membership (id, provider_id, plan_id, source, status, purchased_by_account_id, store_original_transaction_id,
                  store_product_id, starts_at, expires_at, grace_expires_at, auto_renew)
                values (?, ?::uuid, (select id from plan where code = ?), 'APP_STORE', ?, ?::uuid, ?, 'test.product',
                  now() - interval '1 day', now() + make_interval(days => ?), case when ? = 'GRACE' then now() + make_interval(days => ?) end, true)
                """, id, providerId, planCode, status, payerAccountId, newOriginalId(), daysLeft, status, daysLeft);
        return id.toString();
    }

    protected String statusOfRow(String membershipId) {
        return jdbc.queryForObject("select status from provider_membership where id = ?::uuid", String.class, membershipId);
    }

    /** A plan that exists only for the test, with the given entitlements switched on; everything else is off. */
    protected String testPlan(String... enabledKeys) {
        UUID id = UUID.randomUUID();
        String code = "T_" + id.toString().substring(0, 8).toUpperCase();
        jdbc.update("insert into plan (id, code, name) values (?, ?, 'Test plan')", id, code);
        for (String key : new String[] {"MAX_COURSES", "MAX_MANAGERS", "MAX_LOCATIONS", "STATS_FUNNEL", "STATS_DEMAND_INSIGHTS", "EXPORT_EXCEL",
                "REPORT_PDF", "COURSE_SPACE_EVENTS", "CHAT", "FEATURED_PLACEMENT", "STUDENT_MANAGEMENT", "ATTENDANCE", "DUES", "EQUIPMENT"}) {
            boolean on = java.util.Arrays.asList(enabledKeys).contains(key);
            jdbc.update("insert into plan_entitlement (plan_id, feature_key, enabled, limit_value) values (?, ?, ?, null)", id, key, on);
        }
        return code;
    }
}
