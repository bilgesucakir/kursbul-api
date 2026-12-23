package com.kursbul.api.membership;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The default settings ({@code kursbul.membership.enforce=false}, no Apple bundle id): every provider reads as PRO, nothing is
 * gated, old test providers keep working, and the Apple endpoints answer 503 STORE_NOT_CONFIGURED (docs/27).
 */
class MembershipEnforceOffTest extends ApplicationTestBase {

    private static Object ent(String json, String key, String field) {
        List<Object> found = JsonPath.read(json, "$.entitlements[?(@.key=='" + key + "')]." + field);
        return found.isEmpty() ? null : found.get(0);
    }

    private int getStatus(Login who, String url) throws Exception {
        return mvc.perform(authed(getReq(url), who.token())).andReturn().getResponse().getStatus();
    }

    @Test
    void anOldProviderWithoutAMembershipStillPublishesIsPublicAndHasNoLimits() throws Exception {
        Org org = org();
        String tag = newTag();
        ageProvider(org.providerId());

        String json = mvc.perform(authed(getReq("/api/v1/providers/" + org.providerId() + "/membership"), org.owner().token())).andReturn().getResponse().getContentAsString();
        assertThat(read(json, "$.state")).isEqualTo("NONE"); // the fact
        assertThat(read(json, "$.enforce")).isEqualTo("false"); // the rule is off
        // The list says what its plan allows (STARTER when nothing runs), the gates stay open while the rule is off.
        assertThat(ent(json, "MAX_COURSES", "limit")).isEqualTo(10);
        assertThat(ent(json, "MAX_MANAGERS", "limit")).isEqualTo(1);
        assertThat(ent(json, "STATS_FUNNEL", "enabled")).isEqualTo(false);

        // Twelve published courses (STARTER would stop at ten), all public.
        String first = null;
        for (int i = 0; i < 12; i++) {
            Map<String, Object> body = courseBody("ART", tag + " Resim " + i);
            body.put("ageMin", 3);
            body.put("ageMax", 90);
            String id = publish(org.owner(), org.providerId(), body);
            first = first == null ? id : first;
        }
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag + "&size=20"))).hasSize(12);
        assertThat(status("/api/v1/courses/" + first + "/public")).isEqualTo(200);
        assertThat(status("/api/v1/providers/" + org.providerId() + "/public")).isEqualTo(200);

        // Applications work.
        Login applicant = plainUser();
        submit(applicant, adultBody(first, "Ada", "Test"));
    }

    @Test
    void noLimitAndNoFeatureGateAppliesWhileTheRulesAreOff() throws Exception {
        Org org = org();
        String courseId = course(org, "ART", null);
        ageProvider(org.providerId());
        String p = "/api/v1/providers/" + org.providerId();
        String locationBody = locationBody(districtId(34, 0), 40.99, 29.03, false, ALL_ANSWERS, null);
        for (int i = 0; i < 3; i++) {
            assertThat(postAs(org.owner(), p + "/locations", locationBody).getResponse().getStatus()).isEqualTo(201);
        }
        for (int i = 0; i < 12; i++) { // more than the PRO placeholder of 10 managers
            MvcResult r = postAs(org.owner(), p + "/invitations", json("email", uniqueEmail(), "role", "STAFF"));
            assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        }
        assertThat(postAs(org.owner(), p + "/courses/" + courseId + "/events", "{\"title\":\"Match\",\"startsAt\":\"" + Instant.now().plusSeconds(86400) + "\"}")
                .getResponse().getStatus()).isEqualTo(201);
        for (String url : List.of(p + "/stats/funnel", p + "/stats/demand", p + "/exports/stats.xlsx", p + "/exports/summary.pdf")) {
            assertThat(getStatus(org.owner(), url)).as(url).isEqualTo(200);
        }
    }

    /** Before launch Üyelik must still show the limits of the kurum's own plan (owner 2026-12-23: a Başlangıç kurum saw the Pro numbers). */
    @Test
    void theListShowsTheLimitsOfTheOwnPlanBeforeLaunch() throws Exception {
        for (String plan : new String[] {"STARTER", "PRO"}) {
            Org org = org();
            jdbc.update("insert into provider_membership (id, provider_id, plan_id, source, status, store_original_transaction_id, store_product_id, starts_at, expires_at, free_trial) "
                    + "values (gen_random_uuid(), ?::uuid, (select id from plan where code = ?), 'APP_STORE', 'ACTIVE', ?, 'p', now() - interval '1 day', now() + interval '30 days', true)",
                    org.providerId(), plan, "tx-" + UUID.randomUUID());
            String json = mvc.perform(authed(getReq("/api/v1/providers/" + org.providerId() + "/membership"), org.owner().token())).andReturn().getResponse().getContentAsString();
            boolean starter = plan.equals("STARTER");
            assertThat(read(json, "$.planCode")).isEqualTo(plan);
            assertThat(ent(json, "MAX_MANAGERS", "limit")).as(plan).isEqualTo(starter ? 1 : 10);
            assertThat(ent(json, "MAX_COURSES", "limit")).as(plan).isEqualTo(starter ? 10 : null);
            assertThat(ent(json, "MAX_LOCATIONS", "limit")).as(plan).isEqualTo(starter ? 2 : null);
            assertThat(ent(json, "STATS_FUNNEL", "enabled")).as(plan).isEqualTo(!starter);
            // Başlangıç keeps its limits before launch (owner 2026-12-23); Pro stays open until enforce is on.
            MvcResult invite = postAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/invitations", json("email", uniqueEmail(), "role", "STAFF"));
            assertThat(invite.getResponse().getStatus()).as(plan + " " + invite.getResponse().getContentAsString()).isEqualTo(starter ? 403 : 201);
            if (starter) {
                assertThat(read(invite.getResponse().getContentAsString(), "$.code")).isEqualTo("PLAN_LIMIT_REACHED");
                assertThat(read(invite.getResponse().getContentAsString(), "$.details.feature")).isEqualTo("MAX_MANAGERS");
            }
            // Konum: the kurum has one, a second fits, a third is refused on Başlangıç (2), Pro adds freely.
            String loc = locationBody(districtId(34, 0), 40.99, 29.03, false, ALL_ANSWERS, null);
            String locs = "/api/v1/providers/" + org.providerId() + "/locations";
            assertThat(postAs(org.owner(), locs, loc).getResponse().getStatus()).as(plan).isEqualTo(201);
            MvcResult third = postAs(org.owner(), locs, loc);
            assertThat(third.getResponse().getStatus()).as(plan).isEqualTo(starter ? 403 : 201);
            if (starter) {
                assertThat(read(third.getResponse().getContentAsString(), "$.details.feature")).isEqualTo("MAX_LOCATIONS");
                assertThat(read(third.getResponse().getContentAsString(), "$.details.limit")).isEqualTo("2");
            }
        }
    }

    @Test
    void theAppleEndpointsAreNotConfiguredByDefault() throws Exception {
        Org org = org();
        MvcResult n = mvc.perform(postJson("/api/v1/store/apple/notifications", "{\"signedPayload\":\"x.y.z\"}")).andReturn();
        assertThat(n.getResponse().getStatus()).isEqualTo(503);
        assertThat(read(n.getResponse().getContentAsString(), "$.code")).isEqualTo("STORE_NOT_CONFIGURED");
        MvcResult a = postAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/membership/apple", "{\"signedTransaction\":\"x.y.z\"}");
        assertThat(a.getResponse().getStatus()).isEqualTo(503);
        assertThat(read(a.getResponse().getContentAsString(), "$.code")).isEqualTo("STORE_NOT_CONFIGURED");
    }

    @Test
    void thePayerRuleStillEndsAMembershipWhenTheRulesAreOff() throws Exception {
        Org org = org();
        Login payer = manager();
        addMember(org.providerId(), payer.accountId(), "OWNER");
        jdbc.update("""
                insert into provider_membership (id, provider_id, plan_id, source, status, purchased_by_account_id, store_original_transaction_id,
                  store_product_id, starts_at, expires_at)
                values (gen_random_uuid(), ?::uuid, (select id from plan where code = 'PRO'), 'APP_STORE', 'ACTIVE', ?::uuid, ?, 'p', now(), now() + interval '10 days')
                """, org.providerId(), payer.accountId(), "tx-" + java.util.UUID.randomUUID());
        assertThat(mvc.perform(authed(deleteReq("/api/v1/providers/" + org.providerId() + "/members/" + payer.accountId()), payer.token()))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select status from provider_membership where provider_id = ?::uuid", String.class, org.providerId())).isEqualTo("REVOKED");
    }

    private void ageProvider(String providerId) {
        jdbc.update("update provider set created_at = now() - interval '2 months' where id = ?::uuid", providerId);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder deleteReq(String url) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url);
    }
}
