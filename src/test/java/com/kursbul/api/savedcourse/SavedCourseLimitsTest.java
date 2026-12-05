package com.kursbul.api.savedcourse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.kursbul.api.support.ApplicationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The limits of saved courses with small values: 3 courses per account (instead of 500) and 8 changes a minute per account (instead of 120). */
@TestPropertySource(properties = {"kursbul.saved-courses.max=3", "kursbul.rate-limit.saved-courses-per-account-per-minute=8"})
class SavedCourseLimitsTest extends ApplicationTestBase {

    private MvcResult putSave(Login who, String courseId) throws Exception {
        return mvc.perform(authed(put("/api/v1/accounts/" + who.accountId() + "/saved-courses/" + courseId), who.token())).andReturn();
    }

    private int rows(Login who) {
        return jdbc.queryForObject("select count(*) from saved_course where account_id = ?::uuid", Integer.class, who.accountId());
    }

    @Test
    void theNextCourseOverTheLimitIs409AndSavingOneAgainOrAfterRemovingAnotherStillWorks() throws Exception {
        Org o = org();
        Login u = plainUser();
        String c1 = course(o, "ART", null);
        String c2 = course(o, "ART", null);
        String c3 = course(o, "ART", null);
        String c4 = course(o, "ART", null);
        for (String c : new String[] {c1, c2, c3}) {
            assertThat(putSave(u, c).getResponse().getStatus()).isEqualTo(204);
        }
        MvcResult over = putSave(u, c4);
        assertThat(over.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(over.getResponse().getContentAsString(), "$.code")).isEqualTo("SAVED_COURSES_LIMIT");
        assertThat(rows(u)).isEqualTo(3);
        // Saving one that is already saved is not a new one.
        assertThat(putSave(u, c1).getResponse().getStatus()).isEqualTo(204);
        // Another account is not affected; after removing one there is room again.
        Login other = plainUser();
        assertThat(putSave(other, c4).getResponse().getStatus()).isEqualTo(204);
        assertThat(mvc.perform(authed(delete("/api/v1/accounts/" + u.accountId() + "/saved-courses/" + c2), u.token())).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(putSave(u, c4).getResponse().getStatus()).isEqualTo(204);
        assertThat(rows(u)).isEqualTo(3);
    }

    @Test
    void hiddenSavesStillCountTowardsTheLimit() throws Exception {
        Org o = org();
        Login u = plainUser();
        String[] ids = {course(o, "ART", null), course(o, "ART", null), course(o, "ART", null)};
        for (String c : ids) {
            assertThat(putSave(u, c).getResponse().getStatus()).isEqualTo(204);
        }
        courseAction(o.owner(), o.providerId(), ids[0], "unpublish", 200);
        String fourth = course(o, "ART", null);
        MvcResult over = putSave(u, fourth);
        assertThat(over.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(over.getResponse().getContentAsString(), "$.code")).isEqualTo("SAVED_COURSES_LIMIT");
    }

    @Test
    void changesAreLimitedPerAccountAndReadsAreNot() throws Exception {
        Org o = org();
        Login u = plainUser();
        String c = course(o, "ART", null);
        for (int i = 0; i < 8; i++) {
            assertThat(putSave(u, c).getResponse().getStatus()).isEqualTo(204);
        }
        MvcResult ninth = putSave(u, c);
        assertThat(ninth.getResponse().getStatus()).isEqualTo(429);
        assertThat(ninth.getResponse().getHeader("Retry-After")).isNotNull();
        assertThat(read(ninth.getResponse().getContentAsString(), "$.code")).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(mvc.perform(authed(delete("/api/v1/accounts/" + u.accountId() + "/saved-courses/" + c), u.token())).andReturn().getResponse().getStatus()).isEqualTo(429);
        assertThat(rows(u)).isEqualTo(1);
        assertThat(mvc.perform(authed(get("/api/v1/accounts/" + u.accountId() + "/saved-courses"), u.token())).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(authed(get("/api/v1/accounts/" + u.accountId() + "/saved-courses/ids"), u.token())).andReturn().getResponse().getStatus()).isEqualTo(200);
        // Another account has its own budget.
        Login v = plainUser();
        assertThat(putSave(v, c).getResponse().getStatus()).isEqualTo(204);
    }
}
