package com.kursbul.api.membership;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.MembershipTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** {@code POST /providers/{id}/membership/apple}: the owner attaches the purchase the iOS app got from StoreKit 2 (docs/27). */
class AppleAttachTest extends MembershipTestBase {

    private static final String PRO = "test.pro.monthly";

    private Instant in(int days) {
        return Instant.now().plus(Duration.ofDays(days));
    }

    private String attachOk(Login who, String providerId, Map<String, Object> claims) throws Exception {
        MvcResult r = attach(who, providerId, signedTx(claims));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private String attachCode(Login who, String providerId, Map<String, Object> claims, int status) throws Exception {
        MvcResult r = attach(who, providerId, signedTx(claims));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return read(r.getResponse().getContentAsString(), "$.code");
    }

    @Test
    void theOwnerAttachesAPurchaseAndBecomesThePayer() throws Exception {
        Org org = org();
        endFreeMonth(org.providerId());
        String id = newOriginalId();
        String json = attachOk(org.owner(), org.providerId(), tx(org.providerId(), id, PRO, in(30)));
        assertThat(read(json, "$.state")).isEqualTo("ACTIVE");
        assertThat(read(json, "$.planCode")).isEqualTo("PRO");
        assertThat(read(json, "$.purchasedByYou")).isEqualTo("true");
        assertThat(read(json, "$.purchaseHint")).isEqualTo("app");
        assertThat(jdbc.queryForObject("select purchased_by_account_id::text from provider_membership where store_original_transaction_id = ?", String.class, id))
                .isEqualTo(org.owner().accountId());
        // Staff see the same state but are not the payer, and the payer's id is nowhere in the answer.
        String staffJson = membership(org.staff(), org.providerId());
        assertThat(read(staffJson, "$.state")).isEqualTo("ACTIVE");
        assertThat(read(staffJson, "$.purchasedByYou")).isEqualTo("false");
        assertThat(staffJson).doesNotContain(org.owner().accountId());
        // Attaching the same purchase again is fine.
        assertThat(read(attachOk(org.owner(), org.providerId(), tx(org.providerId(), id, PRO, in(30))), "$.state")).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void aNotificationThatCameFirstIsClaimedByTheOwner() throws Exception {
        Org org = org();
        String id = newOriginalId();
        assertThat(postNotification(notification("SUBSCRIBED", "INITIAL_BUY", tx(org.providerId(), id, PRO, in(30)), null)).getResponse().getStatus()).isEqualTo(200);
        assertThat(read(membership(org.owner(), org.providerId()), "$.purchasedByYou")).isEqualTo("false");
        attachOk(org.owner(), org.providerId(), tx(org.providerId(), id, PRO, in(30)));
        assertThat(read(membership(org.owner(), org.providerId()), "$.purchasedByYou")).isEqualTo("true");
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where store_original_transaction_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void theAppAccountTokenMustBeTheProviderId() throws Exception {
        Org org = org();
        Org other = org();
        assertThat(attachCode(org.owner(), org.providerId(), tx(other.providerId(), newOriginalId(), PRO, in(30)), 400)).isEqualTo("APP_ACCOUNT_TOKEN_MISMATCH");
        Map<String, Object> noToken = tx(org.providerId(), newOriginalId(), PRO, in(30));
        noToken.remove("appAccountToken");
        assertThat(attachCode(org.owner(), org.providerId(), noToken, 400)).isEqualTo("APP_ACCOUNT_TOKEN_MISMATCH");
        Map<String, Object> junk = tx(org.providerId(), newOriginalId(), PRO, in(30));
        junk.put("appAccountToken", "not-a-uuid");
        assertThat(attachCode(org.owner(), org.providerId(), junk, 400)).isEqualTo("APP_ACCOUNT_TOKEN_MISMATCH");
        assertThat(read(membership(org.owner(), org.providerId()), "$.state")).isEqualTo("NONE"); // no free month without a purchase
    }

    @Test
    void anUpgradeInsideTheSameSubscriptionUpdatesThePlan() throws Exception {
        Org org = org();
        String id = newOriginalId();
        attachOk(org.owner(), org.providerId(), tx(org.providerId(), id, "test.starter.monthly", in(30)));
        String json = attachOk(org.owner(), org.providerId(), tx(org.providerId(), id, PRO, in(30)));
        assertThat(read(json, "$.planCode")).isEqualTo("PRO");
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
    }

    @Test
    void aSecondSubscriptionOrAnotherStoreIsRefusedWhileOneRuns() throws Exception {
        Org org = org();
        attachOk(org.owner(), org.providerId(), tx(org.providerId(), newOriginalId(), PRO, in(30)));
        assertThat(attachCode(org.owner(), org.providerId(), tx(org.providerId(), newOriginalId(), "test.starter.monthly", in(30)), 409))
                .isEqualTo("MEMBERSHIP_ALREADY_ACTIVE");

        // A membership bought on Google Play: GET shows the source, an App Store purchase is refused.
        Org other = org();
        jdbc.update("""
                insert into provider_membership (id, provider_id, plan_id, source, status, store_original_transaction_id, store_product_id,
                  starts_at, expires_at, auto_renew)
                values (gen_random_uuid(), ?::uuid, (select id from plan where code = 'PRO'), 'GOOGLE_PLAY', 'ACTIVE', ?, 'gp.pro',
                  now() - interval '1 day', now() + interval '20 days', true)
                """, other.providerId(), newOriginalId());
        assertThat(read(membership(other.owner(), other.providerId()), "$.source")).isEqualTo("GOOGLE_PLAY");
        assertThat(attachCode(other.owner(), other.providerId(), tx(other.providerId(), newOriginalId(), PRO, in(30)), 409)).isEqualTo("MEMBERSHIP_ALREADY_ACTIVE");
    }

    @Test
    void theSameOriginalTransactionCannotBelongToTwoProviders() throws Exception {
        Org a = org();
        Org b = org();
        String id = newOriginalId();
        attachOk(a.owner(), a.providerId(), tx(a.providerId(), id, PRO, in(30)));
        // B's owner has a JWS with B's token for the same original transaction id (a replay or a trick).
        assertThat(attachCode(b.owner(), b.providerId(), tx(b.providerId(), id, PRO, in(30)), 409)).isEqualTo("PURCHASE_ALREADY_USED");
        assertThat(jdbc.queryForObject("select provider_id::text from provider_membership where store_original_transaction_id = ?", String.class, id)).isEqualTo(a.providerId());
    }

    @Test
    void anotherOwnerOfTheSameProviderCannotTakeOverThePayersPurchase() throws Exception {
        Org org = org();
        Login second = manager();
        addMember(org.providerId(), second.accountId(), "OWNER");
        String id = newOriginalId();
        attachOk(org.owner(), org.providerId(), tx(org.providerId(), id, PRO, in(30)));
        assertThat(attachCode(second, org.providerId(), tx(org.providerId(), id, PRO, in(30)), 409)).isEqualTo("PURCHASE_ALREADY_USED");
    }

    @Test
    void onlyTheOwnerOfTheProviderMayAttach() throws Exception {
        Org org = org();
        Org other = org();
        String signed = signedTx(tx(org.providerId(), newOriginalId(), PRO, in(30)));
        MvcResult staff = attach(org.staff(), org.providerId(), signed);
        assertThat(staff.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(staff.getResponse().getContentAsString(), "$.code")).isEqualTo("OWNER_ONLY");
        MvcResult outsider = attach(other.owner(), org.providerId(), signed);
        assertThat(outsider.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(outsider.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(attach(plainUser(), org.providerId(), signed).getResponse().getStatus()).isEqualTo(403);
        assertThat(attach(admin(), org.providerId(), signed).getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(postJson("/api/v1/providers/" + org.providerId() + "/membership/apple", "{\"signedTransaction\":\"" + signed + "\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();
    }

    @Test
    void badPurchasesAreRefused() throws Exception {
        Org org = org();
        // Unknown product.
        assertThat(attachCode(org.owner(), org.providerId(), tx(org.providerId(), newOriginalId(), "some.other.product", in(30)), 400)).isEqualTo("UNKNOWN_PRODUCT");
        // Already expired, or revoked by Apple.
        assertThat(attachCode(org.owner(), org.providerId(), tx(org.providerId(), newOriginalId(), PRO, in(-2)), 400)).isEqualTo("PURCHASE_NOT_ACTIVE");
        Map<String, Object> revoked = tx(org.providerId(), newOriginalId(), PRO, in(30));
        revoked.put("revocationDate", Instant.now().toEpochMilli());
        assertThat(attachCode(org.owner(), org.providerId(), revoked, 400)).isEqualTo("PURCHASE_NOT_ACTIVE");
        // Another app, another environment.
        Map<String, Object> foreign = tx(org.providerId(), newOriginalId(), PRO, in(30));
        foreign.put("bundleId", "com.someone.else");
        assertThat(attachCode(org.owner(), org.providerId(), foreign, 400)).isEqualTo("BUNDLE_ID_MISMATCH");
        Map<String, Object> xcode = tx(org.providerId(), newOriginalId(), PRO, in(30));
        xcode.put("environment", "Xcode");
        assertThat(attachCode(org.owner(), org.providerId(), xcode, 400)).isEqualTo("ENVIRONMENT_NOT_ALLOWED");
        // A forged or broken signature.
        MvcResult broken = attach(org.owner(), org.providerId(), "a.b.c");
        assertThat(broken.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(broken.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_SIGNED_DATA");
        // Unknown fields and a missing value are plain 400s.
        assertThat(postAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/membership/apple", "{}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/membership/apple", "{\"signedTransaction\":\"x\",\"planCode\":\"PRO\"}")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from provider_membership where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();
    }

    @Test
    void aMembershipBoughtForAnotherProviderIsNotReadableThroughMyProviderId() throws Exception {
        Org org = org();
        Org other = org();
        attachOk(other.owner(), other.providerId(), tx(other.providerId(), newOriginalId(), PRO, in(30)));
        assertThat(read(membership(org.owner(), org.providerId()), "$.state")).isEqualTo("NONE"); // no free month without a purchase
        assertThat(mvc.perform(authed(getReq("/api/v1/providers/" + other.providerId() + "/membership"), org.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(UUID.fromString(org.providerId())).isNotEqualTo(UUID.fromString(other.providerId()));
    }
}
