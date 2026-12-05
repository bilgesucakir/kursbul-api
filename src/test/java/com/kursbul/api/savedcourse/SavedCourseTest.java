package com.kursbul.api.savedcourse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Saved courses, "Kaydettiklerim" (doc 17): save, unsave, the list with cards, the ids for the hearts, idempotency, courses that
 * are not public (404 when saving, left out of the list and the ids), the cascades and the data export.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SavedCourseTest extends ApplicationTestBase {

    private Org org;

    @BeforeEach
    void fixture() throws Exception {
        if (org == null) {
            org = org();
        }
    }

    // ---------------------------------------------------------------- helpers

    private static String base(Login who) {
        return "/api/v1/accounts/" + who.accountId() + "/saved-courses";
    }

    private MvcResult putSave(Login who, String courseId) throws Exception {
        return mvc.perform(authed(put(base(who) + "/" + courseId), who.token())).andReturn();
    }

    private MvcResult del(Login who, String courseId) throws Exception {
        return mvc.perform(authed(delete(base(who) + "/" + courseId), who.token())).andReturn();
    }

    private void save(Login who, String courseId) throws Exception {
        assertThat(putSave(who, courseId).getResponse().getStatus()).isEqualTo(204);
    }

    private String getOk(Login who, String url) throws Exception {
        MvcResult r = mvc.perform(authed(get(url), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private List<String> ids(Login who) throws Exception {
        return JsonPath.read(getOk(who, base(who) + "/ids"), "$.courseIds");
    }

    private int rows(Login who) {
        return jdbc.queryForObject("select count(*) from saved_course where account_id = ?::uuid", Integer.class, who.accountId());
    }

    private void saveAt(Login who, String courseId, int minutesAgo) {
        jdbc.update("update saved_course set saved_at = now() - make_interval(mins => ?) where account_id = ?::uuid and course_id = ?::uuid",
                minutesAgo, who.accountId(), courseId);
    }

    // ---------------------------------------------------------------- save, list, ids, unsave

    @Test
    void saveListIdsAndUnsaveWorkAndTheListIsNewestFirstWithTheSearchCard() throws Exception {
        Login u = plainUser();
        String c1 = course(org, "ART", null);
        String c2 = course(org, "MUSIC", null);
        save(u, c1);
        save(u, c2);
        saveAt(u, c1, 10);
        saveAt(u, c2, 5);

        String list = getOk(u, base(u));
        assertThat(JsonPath.<List<String>>read(list, "$.items[*].card.id")).containsExactly(c2, c1);
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isEqualTo(2);
        assertThat((String) JsonPath.read(list, "$.items[0].savedAt")).isNotBlank();
        // The card is the public search card: the same fields as in the search results.
        assertThat((String) JsonPath.read(list, "$.items[0].card.id")).isEqualTo(c2);
        assertThat((String) JsonPath.read(list, "$.items[0].card.type")).isEqualTo("MUSIC");
        assertThat((String) JsonPath.read(list, "$.items[0].card.provider.id")).isEqualTo(org.providerId());
        String search = publicOk("/api/v1/courses/search?q=" + JsonPath.<String>read(list, "$.items[0].card.name"));
        List<Object> found = JsonPath.read(search, "$.items[?(@.id=='" + c2 + "')]");
        assertThat(found).hasSize(1);
        assertThat(JsonPath.<Object>read(list, "$.items[0].card")).isEqualTo(found.get(0));
        assertThat(ids(u)).containsExactly(c2, c1);

        // Paging.
        String page2 = getOk(u, base(u) + "?page=1&size=1");
        assertThat(JsonPath.<List<String>>read(page2, "$.items[*].card.id")).containsExactly(c1);
        assertThat(JsonPath.<Integer>read(page2, "$.totalPages")).isEqualTo(2);

        assertThat(del(u, c2).getResponse().getStatus()).isEqualTo(204);
        assertThat(JsonPath.<List<String>>read(getOk(u, base(u)), "$.items[*].card.id")).containsExactly(c1);
        assertThat(ids(u)).containsExactly(c1);
    }

    @Test
    void anAccountSeesOnlyItsOwnSavedCourses() throws Exception {
        Login a = plainUser();
        Login b = plainUser();
        String c = course(org, "ART", null);
        save(a, c);
        assertThat(ids(b)).isEmpty();
        assertThat(JsonPath.<Integer>read(getOk(b, base(b)), "$.totalElements")).isZero();
        assertThat(ids(a)).containsExactly(c);
    }

    @Test
    void savingAndRemovingAreIdempotent() throws Exception {
        Login u = plainUser();
        String c = course(org, "CRAFTS_HOBBIES", null);
        save(u, c);
        String first = jdbc.queryForObject("select saved_at::text from saved_course where account_id = ?::uuid", String.class, u.accountId());
        save(u, c);
        assertThat(rows(u)).isEqualTo(1);
        // Saving again keeps the first time.
        assertThat(jdbc.queryForObject("select saved_at::text from saved_course where account_id = ?::uuid", String.class, u.accountId())).isEqualTo(first);
        assertThat(del(u, c).getResponse().getStatus()).isEqualTo(204);
        assertThat(del(u, c).getResponse().getStatus()).isEqualTo(204);
        assertThat(del(u, UUID.randomUUID().toString()).getResponse().getStatus()).isEqualTo(204);
        assertThat(rows(u)).isZero();
    }

    @Test
    void aCourseThatIsNotPublicCannotBeSavedAndAnUnknownIdLooksTheSame() throws Exception {
        Login u = plainUser();
        MvcResult unknown = putSave(u, UUID.randomUUID().toString());
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(unknown.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        String message = read(unknown.getResponse().getContentAsString(), "$.message");

        String draft = draft(org.owner(), org.providerId(), courseBody("ART", "Taslak " + newTag()));
        String archived = course(org, "ART", null);
        courseAction(org.owner(), org.providerId(), archived, "archive", 200);
        String unpublished = course(org, "ART", null);
        courseAction(org.owner(), org.providerId(), unpublished, "unpublish", 200);
        for (String hidden : List.of(draft, archived, unpublished)) {
            MvcResult r = putSave(u, hidden);
            assertThat(r.getResponse().getStatus()).as(hidden).isEqualTo(404);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
            assertThat(read(r.getResponse().getContentAsString(), "$.message")).isEqualTo(message);
        }
        // A course of a provider whose managers are all suspended is hidden too.
        Org dead = org();
        String deadCourse = course(dead, "ART", null);
        jdbc.update("update account set status = 'DISABLED' where id in (?::uuid, ?::uuid)", dead.owner().accountId(), dead.staff().accountId());
        assertThat(putSave(u, deadCourse).getResponse().getStatus()).isEqualTo(404);
        assertThat(rows(u)).isZero();
    }

    // ---------------------------------------------------------------- courses that stop being public

    @Test
    void aSavedCourseThatIsNotPublicIsLeftOutEverywhereButTheRowStaysAndItComesBackWithItsSavedAt() throws Exception {
        Login u = plainUser();
        String c = course(org, "SPORTS", null);
        String other = course(org, "ART", null);
        save(u, c);
        save(u, other);
        saveAt(u, c, 5);
        saveAt(u, other, 1);
        String savedAt = jdbc.queryForObject("select saved_at::text from saved_course where account_id = ?::uuid and course_id = ?::uuid", String.class, u.accountId(), c);

        courseAction(org.owner(), org.providerId(), c, "unpublish", 200);
        String list = getOk(u, base(u));
        // Gone from the list (items and totals) and from the ids; nothing of it is in the answer.
        assertThat(JsonPath.<List<String>>read(list, "$.items[*].card.id")).containsExactly(other);
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isEqualTo(1);
        assertThat(list).doesNotContain(c);
        assertThat(ids(u)).containsExactly(other);
        // The row is still in the database.
        assertThat(rows(u)).isEqualTo(2);

        // Public again: back, with its original time.
        courseAction(org.owner(), org.providerId(), c, "publish", 200);
        String back = getOk(u, base(u));
        assertThat(JsonPath.<List<String>>read(back, "$.items[*].card.id")).containsExactly(other, c);
        assertThat(jdbc.queryForObject("select saved_at::text from saved_course where account_id = ?::uuid and course_id = ?::uuid", String.class, u.accountId(), c))
                .isEqualTo(savedAt);
        assertThat((String) JsonPath.read(back, "$.items[1].card.id")).isEqualTo(c);
        assertThat(ids(u)).containsExactly(other, c);

        // A hidden course can still be removed.
        courseAction(org.owner(), org.providerId(), c, "unpublish", 200);
        assertThat(del(u, c).getResponse().getStatus()).isEqualTo(204);
        assertThat(rows(u)).isEqualTo(1);
    }

    @Test
    void aDeletedCourseTakesEverySaveWithItButAnArchivedOneKeepsThem() throws Exception {
        Login a = plainUser();
        Login b = plainUser();
        String gone = course(org, "ART", null);
        String archived = course(org, "ART", null);
        for (Login who : List.of(a, b)) {
            save(who, gone);
            save(who, archived);
        }
        assertThat(jdbc.queryForObject("select count(*) from saved_course where course_id = ?::uuid", Integer.class, gone)).isEqualTo(2);
        // Archived: kept but not listed.
        courseAction(org.owner(), org.providerId(), archived, "archive", 200);
        assertThat(jdbc.queryForObject("select count(*) from saved_course where course_id = ?::uuid", Integer.class, archived)).isEqualTo(2);
        assertThat(ids(a)).containsExactly(gone);
        // Deleted through the provider API: really gone, for every account.
        MvcResult del = mvc.perform(authed(delete("/api/v1/providers/" + org.providerId() + "/courses/" + gone), org.owner().token())).andReturn();
        assertThat(del.getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select count(*) from saved_course where course_id = ?::uuid", Integer.class, gone)).isZero();
        assertThat(ids(a)).isEmpty();
        assertThat(ids(b)).isEmpty();
        assertThat(rows(a)).isEqualTo(1);
    }

    @Test
    void aCourseOfASuspendedProviderIsLeftOutAndComesBackWhenTheProviderIsActiveAgain() throws Exception {
        Login u = plainUser();
        Org o = org();
        String c = course(o, "ART", null);
        save(u, c);
        jdbc.update("update account set status = 'DISABLED' where id in (?::uuid, ?::uuid)", o.owner().accountId(), o.staff().accountId());
        String list = getOk(u, base(u));
        assertThat(JsonPath.<List<?>>read(list, "$.items")).isEmpty();
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isZero();
        assertThat(ids(u)).isEmpty();
        assertThat(rows(u)).isEqualTo(1);
        jdbc.update("update account set status = 'ACTIVE' where id in (?::uuid, ?::uuid)", o.owner().accountId(), o.staff().accountId());
        assertThat(ids(u)).containsExactly(c);
        assertThat(JsonPath.<List<String>>read(getOk(u, base(u)), "$.items[*].card.id")).containsExactly(c);
    }

    @Test
    void publicSearchStaysAnonymousAndHasNoSavedFlag() throws Exception {
        Login u = plainUser();
        String c = course(org, "ART", null);
        save(u, c);
        String name = jdbc.queryForObject("select name from course where id = ?::uuid", String.class, c);
        String anonymous = publicOk("/api/v1/courses/search?q=" + name);
        assertThat(anonymous).contains(c).doesNotContain("saved").doesNotContain("Saved");
        MvcResult withToken = mvc.perform(authed(get("/api/v1/courses/search?q=" + name), u.token())).andReturn();
        assertThat(withToken.getResponse().getContentAsString()).isEqualTo(anonymous);
        assertThat(publicOk("/api/v1/courses/" + c + "/public")).doesNotContain("saved");
    }

    // ---------------------------------------------------------------- cascades, export

    @Test
    void theRowsGoWithTheAccountAndWithTheCourse() throws Exception {
        Login u = plainUser();
        Login keeper = plainUser();
        String c1 = course(org, "ART", null);
        String c2 = course(org, "ART", null);
        save(u, c1);
        save(u, c2);
        save(keeper, c1);

        // A deleted course takes its rows (of every account) with it.
        MvcResult gone = mvc.perform(authed(delete("/api/v1/providers/" + org.providerId() + "/courses/" + c2), org.owner().token())).andReturn();
        assertThat(gone.getResponse().getStatus()).isEqualTo(204);
        assertThat(rows(u)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from saved_course where course_id = ?::uuid", Integer.class, c2)).isZero();

        // A deleted account takes its rows with it and leaves the others.
        assertThat(mvc.perform(authed(deleteJson("/api/v1/accounts/" + u.accountId(), json("password", PASSWORD)), u.token())).andReturn()
                .getResponse().getStatus()).isEqualTo(204);
        assertThat(rows(u)).isZero();
        assertThat(rows(keeper)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from course where id = ?::uuid", Integer.class, c1)).isEqualTo(1);
    }

    @Test
    void theDataExportListsTheSavedCoursesAndCountsThemInTheActivityEntry() throws Exception {
        Login u = plainUser();
        String c1 = course(org, "ART", null);
        String c2 = course(org, "MUSIC", null);
        save(u, c1);
        save(u, c2);
        saveAt(u, c1, 10);
        saveAt(u, c2, 5);
        courseAction(org.owner(), org.providerId(), c1, "unpublish", 200);

        String body = getOk(u, "/api/v1/accounts/" + u.accountId() + "/data-export");
        // The account's own list: newest first, hidden courses included (visible=false), with the name and the time.
        assertThat(JsonPath.<List<String>>read(body, "$.savedCourses[*].courseId")).containsExactly(c2, c1);
        assertThat((String) JsonPath.read(body, "$.savedCourses[0].courseName"))
                .isEqualTo(jdbc.queryForObject("select name from course where id = ?::uuid", String.class, c2));
        assertThat((String) JsonPath.read(body, "$.savedCourses[0].savedAt")).isNotBlank();
        assertThat(JsonPath.<Boolean>read(body, "$.savedCourses[0].visible")).isTrue();
        assertThat(JsonPath.<Boolean>read(body, "$.savedCourses[1].visible")).isFalse();
        String details = jdbc.queryForObject("select details::text from activity_log where action = 'ACCOUNT_DATA_EXPORTED' and subject_account_id = ?::uuid limit 1",
                String.class, u.accountId());
        assertThat(details).contains("\"savedCourses\": 2");

        // Nothing saved: the key is there with an empty list.
        Login empty = plainUser();
        assertThat(JsonPath.<List<?>>read(getOk(empty, "/api/v1/accounts/" + empty.accountId() + "/data-export"), "$.savedCourses")).isEmpty();
    }

    @Test
    void savingAndRemovingLeaveNoActivityLogEntry() throws Exception {
        Login u = plainUser();
        String c = course(org, "ART", null);
        int before = jdbc.queryForObject("select count(*) from activity_log where actor_account_id = ?::uuid", Integer.class, u.accountId());
        save(u, c);
        del(u, c);
        assertThat(jdbc.queryForObject("select count(*) from activity_log where actor_account_id = ?::uuid", Integer.class, u.accountId())).isEqualTo(before);
    }

    @Test
    void anotherAccountIdAndNoTokenAreRefused() throws Exception {
        Login a = plainUser();
        Login b = plainUser();
        String c = course(org, "ART", null);
        assertThat(mvc.perform(authed(put(base(b) + "/" + c), a.token())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(authed(get(base(b)), a.token())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(put(base(a) + "/" + c)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(rows(b)).isZero();
        assertThat(rows(a)).isZero();
    }
}
