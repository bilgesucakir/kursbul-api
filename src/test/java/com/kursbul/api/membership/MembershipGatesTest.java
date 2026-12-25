package com.kursbul.api.membership;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.MembershipTestBase;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The membership rules with {@code kursbul.membership.enforce=true} (docs/27): the free period, the publishing gate, the plan
 * limits, the feature gates, what the public sees, the payer rule (Q58) and who may read the membership.
 */
class MembershipGatesTest extends MembershipTestBase {

    // ---------------------------------------------------------------- helpers

    private static Object ent(String json, String key, String field) {
        List<Object> found = JsonPath.read(json, "$.entitlements[?(@.key=='" + key + "')]." + field);
        return found.isEmpty() ? null : found.get(0);
    }

    private MvcResult call(Login who, String method, String url, String body) throws Exception {
        var b = switch (method) {
            case "GET" -> get(url);
            case "DELETE" -> delete(url);
            case "PUT" -> put(url).contentType("application/json").content(body == null ? "" : body);
            default -> post(url, body);
        };
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder post(String url, String body) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url).contentType("application/json").content(body == null ? "" : body);
    }

    private String errorCode(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return read(r.getResponse().getContentAsString(), "$.code");
    }

    private String draftCourse(Org org) throws Exception {
        return draft(org.owner(), org.providerId(), courseBody("ART", "Kurs " + newTag()));
    }

    private int publishedCount(String providerId) {
        return jdbc.queryForObject("select count(*) from course where provider_id = ?::uuid and status = 'PUBLISHED'", Integer.class, providerId);
    }

    // ---------------------------------------------------------------- the plans and the free month

    @Test
    void aNewProviderHasNoMembershipAndTheSmallestLimits() throws Exception {
        Org org = org();
        String json = membership(org.owner(), org.providerId());
        assertThat(read(json, "$.state")).isEqualTo("NONE");
        assertThat(JsonPath.<Object>read(json, "$.planCode")).isNull();
        assertThat(JsonPath.<Boolean>read(json, "$.freeTrial")).isFalse();
        assertThat(JsonPath.<Object>read(json, "$.source")).isNull();
        assertThat(read(json, "$.enforce")).isEqualTo("true");
        assertThat(read(json, "$.purchaseHint")).isEqualTo("app");
        // Nothing runs: the limits of the smallest plan apply to what the owner prepares.
        assertThat(ent(json, "MAX_COURSES", "limit")).isEqualTo(10);
        assertThat(ent(json, "STATS_FUNNEL", "enabled")).isEqualTo(false);
        assertThat(ent(json, "MAX_MANAGERS", "used")).isEqualTo(2); // the owner and the staff member
        assertThat((List<?>) JsonPath.read(json, "$.entitlements")).hasSize(14);
    }

    /** The four cases (owner 2026-12-23): Başlangıç, Başlangıç in its free month, Pro, Pro in its free month. The free month has its plan's entitlements. */
    @Test
    void theFreeMonthBelongsToAPlanAndHasThatPlansEntitlements() throws Exception {
        for (String plan : new String[] {"STARTER", "PRO"}) {
            for (boolean trial : new boolean[] {true, false}) {
                Org org = org();
                if (trial) {
                    giveTrial(org.providerId(), plan);
                } else {
                    giveMembership(org.providerId(), plan, "ACTIVE", 20, null);
                }
                String json = membership(org.owner(), org.providerId());
                String what = plan + (trial ? " in its free month" : "");
                assertThat(read(json, "$.state")).as(what).isEqualTo("ACTIVE");
                assertThat(read(json, "$.planCode")).as(what).isEqualTo(plan);
                assertThat(JsonPath.<Boolean>read(json, "$.freeTrial")).as(what).isEqualTo(trial);
                assertThat(read(json, "$.source")).as(what).isEqualTo("APP_STORE");
                Instant ends = Instant.parse(read(json, "$.expiresAt"));
                assertThat(ends).as(what).isBetween(Instant.now().plusSeconds(3600L * 24 * 19), Instant.now().plusSeconds(3600L * 24 * 21));
                boolean pro = plan.equals("PRO");
                assertThat(ent(json, "STATS_FUNNEL", "enabled")).as(what).isEqualTo(pro);
                assertThat(ent(json, "STUDENT_MANAGEMENT", "enabled")).as(what).isEqualTo(pro);
                assertThat(ent(json, "MAX_COURSES", "limit")).as(what).isEqualTo(pro ? null : 10);
                // Either way the kurum may publish: the free month is a running membership.
                String courseId = draftCourse(org);
                courseAction(org.owner(), org.providerId(), courseId, "publish", 200);
            }
        }
    }

    @Test
    void whenTheFreeMonthEndsWithoutAPurchaseTheStateIsNone() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO");
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("ACTIVE");
        endFreeMonth(org.providerId());
        String json = membership(org.owner(), org.providerId());
        assertThat(read(json, "$.state")).isEqualTo("NONE");
        assertThat(JsonPath.<Boolean>read(json, "$.freeTrial")).isFalse();
    }

    // ---------------------------------------------------------------- the publishing gate

    @Test
    void publishingNeedsTheFreePeriodOrAMembershipButDraftsStayOpen() throws Exception {
        Org org = org();
        String courseId = draftCourse(org);
        endFreeMonth(org.providerId());

        assertThat(errorCode(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/publish", null), 403))
                .isEqualTo("MEMBERSHIP_REQUIRED");
        // Drafts and editing are still allowed.
        draftCourse(org);
        Map<String, Object> edit = courseBody("ART", "Edited " + newTag());
        edit.put("version", 0);
        MvcResult updated = call(org.owner(), "PUT", "/api/v1/providers/" + org.providerId() + "/courses/" + courseId, toJson(edit));
        assertThat(updated.getResponse().getStatus()).as(updated.getResponse().getContentAsString()).isEqualTo(200);

        // An expired or revoked row does not help, an ended one neither.
        giveMembership(org.providerId(), "PRO", "EXPIRED", 10, null);
        giveMembership(org.providerId(), "PRO", "REVOKED", 10, null);
        giveMembership(org.providerId(), "PRO", "ACTIVE", -1, null);
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("NONE");
        assertThat(errorCode(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/publish", null), 403))
                .isEqualTo("MEMBERSHIP_REQUIRED");

        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        courseAction(org.owner(), org.providerId(), courseId, "publish", 200);
        assertThat(publishedCount(org.providerId())).isEqualTo(1);
    }

    @Test
    void aGraceMembershipStillPublishesAndShowsState() throws Exception {
        Org org = org();
        String courseId = draftCourse(org);
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "PRO", "GRACE", 3, null);
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("GRACE");
        courseAction(org.owner(), org.providerId(), courseId, "publish", 200);
    }

    // ---------------------------------------------------------------- plan limits

    @Test
    void maxCoursesBlocksThePublishingBeyondTheLimitAndAnUnpublishMakesRoom() throws Exception {
        Org org = org();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            ids.add(draftCourse(org));
        }
        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null);
        endFreeMonth(org.providerId());
        for (int i = 0; i < 10; i++) {
            courseAction(org.owner(), org.providerId(), ids.get(i), "publish", 200);
        }
        MvcResult blocked = call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/courses/" + ids.get(10) + "/publish", null);
        assertThat(errorCode(blocked, 403)).isEqualTo("PLAN_LIMIT_REACHED");
        String body = blocked.getResponse().getContentAsString();
        // The details name the limit, so the apps can say "Başlangıç: 10 kurs" (owner 2026-12-23)
        assertThat(read(body, "$.details.feature")).isEqualTo("MAX_COURSES");
        assertThat(read(body, "$.details.limit")).isEqualTo("10");
        assertThat(read(body, "$.details.planCode")).isEqualTo("STARTER");
        assertThat(read(body, "$.message")).contains("Starter plan (10)");
        String json = membership(org.owner(), org.providerId());
        assertThat(ent(json, "MAX_COURSES", "used")).isEqualTo(10);
        assertThat(ent(json, "MAX_COURSES", "limit")).isEqualTo(10);

        courseAction(org.owner(), org.providerId(), ids.get(0), "unpublish", 200);
        courseAction(org.owner(), org.providerId(), ids.get(10), "publish", 200);
    }

    @Test
    void courseDataAboveTheLimitAfterADowngradeStaysAndOnlyNewAdditionsAreBlocked() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        for (int i = 0; i < 12; i++) {
            publish(org.owner(), org.providerId(), courseBody("ART", "Kurs " + newTag())); // Pro in its free month: no limit
        }
        assertThat(publishedCount(org.providerId())).isEqualTo(12);
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null);
        assertThat(publishedCount(org.providerId())).isEqualTo(12); // nothing was unpublished
        String extra = draftCourse(org);
        assertThat(errorCode(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/courses/" + extra + "/publish", null), 403)).isEqualTo("PLAN_LIMIT_REACHED");
        assertThat(ent(membership(org.owner(), org.providerId()), "MAX_COURSES", "used")).isEqualTo(12);
    }

    @Test
    void maxLocationsBlocksAnotherVenue() throws Exception {
        Org org = org(); // one venue already
        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null);
        endFreeMonth(org.providerId());
        String body = locationBody(districtId(34, 0), 40.99, 29.03, false, ALL_ANSWERS, null);
        assertThat(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/locations", body).getResponse().getStatus()).isEqualTo(201); // STARTER: 2 venues
        assertThat(errorCode(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/locations", body), 403)).isEqualTo("PLAN_LIMIT_REACHED");

        Org big = org();
        giveMembership(big.providerId(), "PRO", "ACTIVE", 10, null);
        endFreeMonth(big.providerId());
        assertThat(call(big.owner(), "POST", "/api/v1/providers/" + big.providerId() + "/locations", body).getResponse().getStatus()).isEqualTo(201);
        assertThat(call(big.owner(), "POST", "/api/v1/providers/" + big.providerId() + "/locations", body).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void afterADowngradeWhatExistsStaysAndOnlyNewAdditionsAreBlocked() throws Exception {
        Org org = org(); // owner + staff = 2 managers, 1 venue
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String body = locationBody(districtId(34, 0), 40.99, 29.03, false, ALL_ANSWERS, null);
        for (int i = 0; i < 2; i++) { // 3 venues during the free month
            assertThat(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/locations", body).getResponse().getStatus()).isEqualTo(201);
        }
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null); // limits: 2 venues, 1 manager
        String json = membership(org.owner(), org.providerId());
        assertThat(ent(json, "MAX_LOCATIONS", "used")).isEqualTo(3);
        assertThat(ent(json, "MAX_MANAGERS", "used")).isEqualTo(2);
        // Nothing is hidden or removed: the venues are all listed, the staff member still has access.
        assertThat(JsonPath.<Integer>read(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/locations", null).getResponse().getContentAsString(), "$.length()")).isEqualTo(3);
        assertThat(call(org.staff(), "GET", "/api/v1/providers/" + org.providerId() + "/membership", null).getResponse().getStatus()).isEqualTo(200);
        // Only new additions are blocked.
        assertThat(errorCode(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/locations", body), 403)).isEqualTo("PLAN_LIMIT_REACHED");
        assertThat(errorCode(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/invitations", json("email", uniqueEmail(), "role", "STAFF")), 403))
                .isEqualTo("PLAN_LIMIT_REACHED");
    }

    @Test
    void maxManagersCountsMembersAndOpenInvitations() throws Exception {
        Org small = org(); // owner + staff = 2
        giveMembership(small.providerId(), "STARTER", "ACTIVE", 10, null);
        endFreeMonth(small.providerId());
        String invite = json("email", uniqueEmail(), "role", "STAFF");
        assertThat(errorCode(call(small.owner(), "POST", "/api/v1/providers/" + small.providerId() + "/invitations", invite), 403)).isEqualTo("PLAN_LIMIT_REACHED");

        Org big = org();
        giveMembership(big.providerId(), "PRO", "ACTIVE", 10, null);
        endFreeMonth(big.providerId());
        for (int i = 0; i < 8; i++) { // 2 members + 8 invitations = 10
            MvcResult r = call(big.owner(), "POST", "/api/v1/providers/" + big.providerId() + "/invitations", json("email", uniqueEmail(), "role", "STAFF"));
            assertThat(r.getResponse().getStatus()).as("invitation " + i + " " + r.getResponse().getContentAsString()).isEqualTo(201);
        }
        assertThat(ent(membership(big.owner(), big.providerId()), "MAX_MANAGERS", "used")).isEqualTo(10);
        MvcResult proFull = call(big.owner(), "POST", "/api/v1/providers/" + big.providerId() + "/invitations", json("email", uniqueEmail(), "role", "STAFF"));
        assertThat(errorCode(proFull, 403)).isEqualTo("PLAN_LIMIT_REACHED");
        // Pro only hears that the limit for this is reached, the plan is not named
        assertThat(read(proFull.getResponse().getContentAsString(), "$.message")).isEqualTo("You have reached the limit for this.");
        assertThat(read(proFull.getResponse().getContentAsString(), "$.details.planCode")).isEqualTo("PRO");
    }

    // ---------------------------------------------------------------- feature gates

    @Test
    void featuresThePlanLacksAre403AndTheBasicStatsStayOpen() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String courseId = course(org, "ART", null); // published during the free month
        String p = "/api/v1/providers/" + org.providerId();
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null);
        // STARTER has the Excel exports and announcements but no course-space events, funnel, demand or PDF (owner 2026-12-06).
        assertThat(errorCode(call(org.owner(), "POST", p + "/courses/" + courseId + "/events", "{\"title\":\"Match\",\"startsAt\":\"" + Instant.now().plusSeconds(86400) + "\"}"), 403))
                .isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        assertThat(call(org.owner(), "POST", p + "/courses/" + courseId + "/announcements", "{\"title\":\"Hello\",\"body\":\"Welcome\"}").getResponse().getStatus()).isEqualTo(201);
        for (String url : List.of(p + "/stats/funnel", p + "/stats/demand", p + "/exports/summary.pdf")) {
            assertThat(errorCode(call(org.owner(), "GET", url, null), 403)).as(url).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        }
        // STARTER may export its applicants (EXPORT_EXCEL on), but the stats workbook contains the funnel, which it lacks.
        assertThat(errorCode(call(org.owner(), "GET", p + "/exports/stats.xlsx", null), 403)).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        assertThat(call(org.owner(), "GET", p + "/courses/" + courseId + "/exports/applicants.xlsx?acknowledgeKvkk=true", null).getResponse().getStatus())
                .isNotEqualTo(403);
        for (String url : List.of(p + "/stats/overview", p + "/stats/applications", p + "/stats/who-applies")) {
            assertThat(call(org.owner(), "GET", url, null).getResponse().getStatus()).as(url).isEqualTo(200);
        }
    }

    /** Page views belong to STATS_FUNNEL, so the overview (basic stats) must not carry them for Başlangıç (owner 2026-12-25). */
    @Test
    void theOverviewSendsPageViewsOnlyToPlansWithTheFunnel() throws Exception {
        for (String plan : List.of("STARTER", "PRO")) {
            Org org = org();
            giveTrial(org.providerId(), "PRO"); // Pro in its free month
            String courseId = course(org, "ART", null);
            jdbc.update("insert into course_daily_counter (course_id, day, impressions, page_views, contact_taps, apply_starts) "
                    + "values (?::uuid, current_date - 2, 100, 20, 4, 12)", courseId);
            endFreeMonth(org.providerId());
            giveMembership(org.providerId(), plan, "ACTIVE", 10, null);
            MvcResult r = call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/stats/overview", null);
            String json = r.getResponse().getContentAsString();
            assertThat(r.getResponse().getStatus()).as(json).isEqualTo(200);
            Integer expected = "PRO".equals(plan) ? 20 : null;
            assertThat((Integer) JsonPath.read(json, "$.courses[0].pageViews")).as(plan).isEqualTo(expected);
            assertThat((Integer) JsonPath.read(json, "$.totals.pageViews")).as(plan).isEqualTo(expected);
            assertThat((Integer) JsonPath.read(json, "$.courses[0].popularityRank")).as(plan).isEqualTo(1);
        }
    }

    @Test
    void courseSpaceEventsAreGatedByTheirOwnEntitlement() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String courseId = course(org, "ART", null);
        String p = "/api/v1/providers/" + org.providerId();
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), testPlan("CHAT"), "ACTIVE", 10, null);
        String event = "{\"title\":\"Match\",\"startsAt\":\"" + Instant.now().plusSeconds(86400) + "\"}";
        assertThat(errorCode(call(org.owner(), "POST", p + "/courses/" + courseId + "/events", event), 403)).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        // Announcements are not gated, and reading events stays possible.
        assertThat(call(org.owner(), "POST", p + "/courses/" + courseId + "/announcements", "{\"title\":\"Hello\",\"body\":\"Welcome\"}").getResponse().getStatus()).isEqualTo(201);
        assertThat(call(org.owner(), "GET", p + "/courses/" + courseId + "/events", null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void aPlanWithTheFeaturesOpensEveryGate() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String courseId = course(org, "ART", null);
        String p = "/api/v1/providers/" + org.providerId();
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        assertThat(call(org.owner(), "POST", p + "/courses/" + courseId + "/events", "{\"title\":\"Match\",\"startsAt\":\"" + Instant.now().plusSeconds(86400) + "\"}")
                .getResponse().getStatus()).isEqualTo(201);
        for (String url : List.of(p + "/stats/funnel", p + "/stats/demand", p + "/exports/stats.xlsx", p + "/exports/summary.pdf",
                p + "/courses/" + courseId + "/exports/applicants.xlsx?acknowledgeKvkk=true")) {
            MvcResult r = call(org.owner(), "GET", url, null);
            assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        }
    }

    // ---------------------------------------------------------------- what the public sees

    @Test
    void aProviderWithoutMembershipIsHiddenEverywherePublicAndTheDataIsKept() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month
        String tag = newTag();
        String courseId = publish(org.owner(), org.providerId(), courseBody("ART", tag + " Resim"));
        Login fan = plainUser();
        assertThat(call(fan, "PUT", "/api/v1/accounts/" + fan.accountId() + "/saved-courses/" + courseId, null).getResponse().getStatus()).isEqualTo(204);
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(200);
        assertThat(status("/api/v1/providers/" + org.providerId() + "/public")).isEqualTo(200);

        endFreeMonth(org.providerId());
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).isEmpty();
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(404);
        assertThat(status("/api/v1/providers/" + org.providerId() + "/public")).isEqualTo(404);
        String saved = call(fan, "GET", "/api/v1/accounts/" + fan.accountId() + "/saved-courses", null).getResponse().getContentAsString();
        assertThat((List<?>) JsonPath.read(saved, "$.items")).isEmpty();
        // Still there for the owner and still saved.
        assertThat(jdbc.queryForObject("select count(*) from saved_course where course_id = ?::uuid", Integer.class, courseId)).isEqualTo(1);
        assertThat(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/courses/" + courseId, null).getResponse().getStatus()).isEqualTo(200);

        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null);
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).hasSize(1);
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(200);
        saved = call(fan, "GET", "/api/v1/accounts/" + fan.accountId() + "/saved-courses", null).getResponse().getContentAsString();
        assertThat((List<?>) JsonPath.read(saved, "$.items")).hasSize(1);
    }

    // ---------------------------------------------------------------- Q58: the payer rule

    @Test
    void whenThePayerLeavesTheMembershipEnds() throws Exception {
        Org org = org();
        Login payer = manager();
        addMember(org.providerId(), payer.accountId(), "OWNER");
        endFreeMonth(org.providerId());
        String membershipId = giveMembership(org.providerId(), "PRO", "ACTIVE", 10, payer.accountId());
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("ACTIVE");

        assertThat(call(payer, "DELETE", "/api/v1/providers/" + org.providerId() + "/members/" + payer.accountId(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(statusOfRow(membershipId)).isEqualTo("REVOKED");
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("NONE");
        assertThat(jdbc.queryForObject("select count(*) from activity_log where provider_id = ?::uuid and action = 'MEMBERSHIP_REVOKED'", Integer.class, org.providerId())).isEqualTo(1);
    }

    @Test
    void whenThePayerIsRemovedTheMembershipEnds() throws Exception {
        Org org = org();
        Login payer = manager();
        addMember(org.providerId(), payer.accountId(), "OWNER");
        String membershipId = giveMembership(org.providerId(), "PRO", "ACTIVE", 10, payer.accountId());
        assertThat(call(org.owner(), "DELETE", "/api/v1/providers/" + org.providerId() + "/members/" + payer.accountId(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(statusOfRow(membershipId)).isEqualTo("REVOKED");
    }

    @Test
    void whenOwnershipIsHandedOverTheMembershipOfTheOldOwnerEnds() throws Exception {
        Org org = org();
        Login newOwner = manager();
        addMember(org.providerId(), newOwner.accountId(), "STAFF");
        String membershipId = giveMembership(org.providerId(), "PRO", "ACTIVE", 10, org.owner().accountId());
        String base = "/api/v1/providers/" + org.providerId() + "/members/";
        assertThat(call(org.owner(), "PUT", base + newOwner.accountId(), "{\"role\":\"OWNER\"}").getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOfRow(membershipId)).isEqualTo("ACTIVE"); // still an owner
        assertThat(call(newOwner, "PUT", base + org.owner().accountId(), "{\"role\":\"STAFF\"}").getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOfRow(membershipId)).isEqualTo("REVOKED");
    }

    @Test
    void whenThePayersAccountIsDeletedTheMembershipEnds() throws Exception {
        Org org = org();
        Login payer = manager();
        addMember(org.providerId(), payer.accountId(), "OWNER");
        endFreeMonth(org.providerId());
        String membershipId = giveMembership(org.providerId(), "PRO", "ACTIVE", 10, payer.accountId());
        MvcResult r = mvc.perform(authed(deleteJson("/api/v1/accounts/" + payer.accountId(), json("password", PASSWORD)), payer.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(statusOfRow(membershipId)).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("select purchased_by_account_id from provider_membership where id = ?::uuid", String.class, membershipId)).isNull();
        assertThat(stateOf(org.owner(), org.providerId())).isEqualTo("NONE");
    }

    @Test
    void membersThatDidNotPayCanLeaveWithoutEndingTheMembership() throws Exception {
        Org org = org();
        Login otherOwner = manager();
        addMember(org.providerId(), otherOwner.accountId(), "OWNER");
        String membershipId = giveMembership(org.providerId(), "PRO", "ACTIVE", 10, org.owner().accountId());
        // Another owner is demoted, the staff member leaves, the other owner is removed: the payer stays an owner.
        String base = "/api/v1/providers/" + org.providerId() + "/members/";
        assertThat(call(org.owner(), "PUT", base + otherOwner.accountId(), "{\"role\":\"STAFF\"}").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(org.staff(), "DELETE", base + org.staff().accountId(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(call(org.owner(), "DELETE", base + otherOwner.accountId(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(statusOfRow(membershipId)).isEqualTo("ACTIVE");
        // A payer that is only demoted to staff is no owner any more.
        Login second = manager();
        addMember(org.providerId(), second.accountId(), "OWNER");
        assertThat(call(second, "PUT", base + org.owner().accountId(), "{\"role\":\"STAFF\"}").getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOfRow(membershipId)).isEqualTo("REVOKED");
    }

    // ---------------------------------------------------------------- who may read it

    @Test
    void ownerStaffAndAdminReadTheMembershipOthersDoNot() throws Exception {
        Org org = org();
        Org other = org();
        String url = "/api/v1/providers/" + org.providerId() + "/membership";
        assertThat(call(org.owner(), "GET", url, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(org.staff(), "GET", url, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(admin(), "GET", url, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(other.owner(), "GET", url, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(plainUser(), "GET", url, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(url)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(call(org.owner(), "GET", "/api/v1/providers/" + java.util.UUID.randomUUID() + "/membership", null).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void theAdminProviderViewShowsTheMembershipButTheAdminCannotGrantAPlan() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "STARTER"); // Başlangıç in its free month
        Login admin = admin();
        MvcResult r = call(admin, "GET", "/api/v1/admin/providers/" + org.providerId(), null);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        String json = r.getResponse().getContentAsString();
        assertThat(read(json, "$.membership.state")).isEqualTo("ACTIVE");
        assertThat(read(json, "$.membership.planCode")).isEqualTo("STARTER");
        assertThat(JsonPath.<Boolean>read(json, "$.membership.freeTrial")).isTrue();
        // No grant route exists (Q57): a membership write on the admin paths is not found or not allowed.
        int status = call(admin, "POST", "/api/v1/admin/providers/" + org.providerId() + "/membership", "{\"planCode\":\"PRO\"}").getResponse().getStatus();
        assertThat(status).isIn(404, 405);
    }
}
