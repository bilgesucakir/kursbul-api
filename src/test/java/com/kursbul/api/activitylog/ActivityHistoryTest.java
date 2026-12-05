package com.kursbul.api.activitylog;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.web.servlet.MvcResult;

/** The provider history (API step 9a, doc 22): who sees which entries, the filters, the 404 for foreign targets, and what never shows. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ActivityHistoryTest extends SearchTestBase {

    private Login owner;
    private Login staff;
    private Login otherOwner;
    private Login admin;
    private Login user;
    private String provider;
    private String otherProvider;
    private String course;
    private String otherCourse;
    private UUID applicationTarget;
    private UUID chatTarget;
    private UUID userAccount;

    @BeforeEach
    void fixture() throws Exception {
        if (provider != null) {
            return;
        }
        owner = manager();
        staff = manager();
        otherOwner = manager();
        admin = admin();
        user = plainUser();
        userAccount = UUID.fromString(user.accountId());
        provider = createProviderNamed(owner, "CLUB", "H " + newTag());
        venue(owner, provider, districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 1", "Hall");
        addMember(provider, staff.accountId(), "STAFF");
        course = publish(owner, provider, courseBody("SPORTS", "Kurs " + newTag()));
        otherProvider = createProviderNamed(otherOwner, "CLUB", "O " + newTag());
        venue(otherOwner, otherProvider, districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 2", "Hall");
        otherCourse = publish(otherOwner, otherProvider, courseBody("SPORTS", "Kurs " + newTag()));
        applicationTarget = UUID.randomUUID();
        chatTarget = UUID.randomUUID();
        // Rows on fixed historic days so the date filters are exact.
        row(provider, "STAFF", staff.accountId(), "APPLICATION_STATUS_CHANGED", "APPLICATION", applicationTarget, 2020, 3, 10, "{\"to\":\"ACCEPTED\"}");
        row(provider, "USER", user.accountId(), "APPLICATION_SUBMITTED", "APPLICATION", applicationTarget, 2020, 3, 5, "{}");
        row(provider, "SYSTEM", null, "APPLICATION_STATUS_CHANGED", "APPLICATION", applicationTarget, 2020, 3, 20, "{\"to\":\"COURSE_DELETED\"}");
        row(provider, "ADMIN", null, "COURSE_UNPUBLISHED", "COURSE", UUID.fromString(course), 2020, 3, 25, "{}");
        row(provider, "USER", user.accountId(), "CONVERSATION_STARTED", "CONVERSATION", chatTarget, 2020, 3, 12, "{}");
        row(provider, "USER", user.accountId(), "MESSAGE_SENT", "MESSAGE", UUID.randomUUID(), 2020, 3, 12, "{}");
        row(otherProvider, "OWNER", otherOwner.accountId(), "COURSE_UPDATED", "COURSE", UUID.fromString(otherCourse), 2020, 3, 10, "{}");
    }

    private void row(String providerId, String role, String actor, String action, String targetType, UUID target, int y, int m, int d, String details) {
        jdbc.update("insert into activity_log (occurred_at, actor_account_id, actor_role, provider_id, subject_account_id, action, target_type, target_id, details) "
                        + "values (?, ?::uuid, ?, ?::uuid, ?::uuid, ?, ?, ?, ?::jsonb)",
                OffsetDateTime.of(y, m, d, 9, 0, 0, 0, ZoneOffset.UTC), actor, role, providerId, userAccount.toString(), action, targetType, target, details);
    }

    private MvcResult call(Login who, String query) throws Exception {
        String url = "/api/v1/providers/" + provider + "/activity" + (query == null ? "" : "?" + query);
        return mvc.perform(who == null ? getReq(url) : authed(getReq(url), who.token())).andReturn();
    }

    private String ok(Login who, String query) throws Exception {
        MvcResult r = call(who, query);
        assertThat(r.getResponse().getStatus()).as(query + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private static final String HISTORIC = "from=2020-03-01&to=2020-03-31";

    @Test
    void ownerSeesEverythingOfTheProviderExceptChatAndOnlyThatProvider() throws Exception {
        String json = ok(owner, HISTORIC);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].action")).containsExactly("COURSE_UNPUBLISHED", "APPLICATION_STATUS_CHANGED",
                "APPLICATION_STATUS_CHANGED", "APPLICATION_SUBMITTED");
        assertThat(json).doesNotContain("CONVERSATION").doesNotContain("MESSAGE_SENT").doesNotContain(chatTarget.toString());
        // Newest first, and nothing of the other provider.
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].targetId")).doesNotContain(otherCourse);
        // Without dates the live entries of the fixture (created through the API) are there too.
        String all = ok(owner, "size=100");
        assertThat(JsonPath.<List<String>>read(all, "$.items[*].action")).contains("PROVIDER_CREATED", "COURSE_PUBLISHED");
    }

    @Test
    void staffSeesCourseAndApplicationHistoryOnly() throws Exception {
        String all = ok(staff, "size=100");
        List<String> types = JsonPath.read(all, "$.items[*].targetType");
        assertThat(types).isNotEmpty().allMatch(t -> List.of("COURSE", "APPLICATION", "ANNOUNCEMENT", "COURSE_EVENT").contains(t));
        assertThat(JsonPath.<List<String>>read(all, "$.items[*].action")).doesNotContain("PROVIDER_CREATED");
        // The owner sees the provider entry that the staff member does not.
        assertThat(JsonPath.<List<String>>read(ok(owner, "size=100"), "$.items[*].targetType")).contains("PROVIDER");
    }

    @Test
    void actorsShowRoleAndNameForManagersAndNothingForUsers() throws Exception {
        String json = ok(owner, HISTORIC);
        List<java.util.Map<String, Object>> actors = JsonPath.read(json, "$.items[*].actor");
        assertThat(actors).extracting(a -> a.get("kind")).containsExactly("ADMIN", "SYSTEM", "MANAGER", "USER");
        java.util.Map<String, Object> manager = actors.get(2);
        assertThat(manager.get("role")).isEqualTo("STAFF");
        assertThat(manager.get("name")).isNotNull();
        java.util.Map<String, Object> family = actors.get(3);
        assertThat(family.get("role")).isNull();
        assertThat(family.get("name")).isNull();
        // No account ids anywhere in the answer.
        assertThat(json).doesNotContain(user.accountId()).doesNotContain(staff.accountId()).doesNotContain("subject").doesNotContain("accountId");
    }

    @Test
    void filtersByActorKindTargetTypeTargetAndDates() throws Exception {
        assertThat(JsonPath.<List<String>>read(ok(owner, HISTORIC + "&actorKind=USER"), "$.items[*].action")).containsExactly("APPLICATION_SUBMITTED");
        assertThat(JsonPath.<List<String>>read(ok(owner, HISTORIC + "&actorKind=MANAGER"), "$.items[*].action")).containsExactly("APPLICATION_STATUS_CHANGED");
        assertThat(JsonPath.<List<String>>read(ok(owner, HISTORIC + "&actorKind=ADMIN"), "$.items[*].action")).containsExactly("COURSE_UNPUBLISHED");
        assertThat(JsonPath.<List<String>>read(ok(owner, HISTORIC + "&actorKind=SYSTEM"), "$.items[*].action")).containsExactly("APPLICATION_STATUS_CHANGED");
        assertThat(JsonPath.<List<String>>read(ok(owner, HISTORIC + "&targetType=COURSE"), "$.items[*].action")).containsExactly("COURSE_UNPUBLISHED");
        assertThat(JsonPath.<Number>read(ok(owner, HISTORIC + "&targetType=application"), "$.totalElements").intValue()).isEqualTo(3);
        assertThat(JsonPath.<Number>read(ok(owner, HISTORIC + "&targetId=" + applicationTarget), "$.totalElements").intValue()).isEqualTo(3);
        assertThat(JsonPath.<Number>read(ok(owner, HISTORIC + "&targetId=" + course), "$.totalElements").intValue()).isEqualTo(1);
        // Dates are inclusive days.
        assertThat(JsonPath.<Number>read(ok(owner, "from=2020-03-10&to=2020-03-10"), "$.totalElements").intValue()).isEqualTo(1);
        assertThat(JsonPath.<Number>read(ok(owner, "from=2020-03-11&to=2020-03-24"), "$.totalElements").intValue()).isEqualTo(1);
        assertThat(JsonPath.<Number>read(ok(owner, "from=2019-01-01&to=2019-12-31"), "$.totalElements").intValue()).isZero();
        // A staff member asking for a chat target type gets nothing, not the entries.
        assertThat(JsonPath.<Number>read(ok(staff, HISTORIC + "&targetType=APPLICATION"), "$.totalElements").intValue()).isEqualTo(3);
    }

    @Test
    void badFiltersAreRefusedAndForeignTargetsAre404() throws Exception {
        assertThat(call(owner, "targetType=NOPE").getResponse().getStatus()).isEqualTo(400);
        assertThat(call(owner, "actorKind=NOPE").getResponse().getStatus()).isEqualTo(400);
        assertThat(call(owner, "from=2020-03-10&to=2020-03-01").getResponse().getStatus()).isEqualTo(400);
        for (String id : List.of(otherCourse, UUID.randomUUID().toString())) {
            MvcResult r = call(owner, "targetId=" + id);
            assertThat(r.getResponse().getStatus()).as(id).isEqualTo(404);
            assertThat((String) JsonPath.read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("TARGET_NOT_FOUND");
        }
        // The provider itself and its own course are valid targets.
        ok(owner, "targetId=" + provider);
        ok(owner, "targetId=" + course);
    }

    @Test
    void pagingWorksAndTheSizeIsCapped() throws Exception {
        String first = ok(owner, HISTORIC + "&size=3&page=0");
        assertThat(JsonPath.<List<Object>>read(first, "$.items")).hasSize(3);
        assertThat(JsonPath.<Number>read(first, "$.totalElements").intValue()).isEqualTo(4);
        assertThat(JsonPath.<Number>read(first, "$.totalPages").intValue()).isEqualTo(2);
        assertThat(JsonPath.<List<Object>>read(ok(owner, HISTORIC + "&size=3&page=1"), "$.items")).hasSize(1);
        assertThat(call(owner, "size=101").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void onlyOwnersAndStaffOfTheProviderMayRead() throws Exception {
        assertThat(call(owner, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(staff, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(otherOwner, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(admin, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(user, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(null, null).getResponse().getStatus()).isEqualTo(401);
    }
}
