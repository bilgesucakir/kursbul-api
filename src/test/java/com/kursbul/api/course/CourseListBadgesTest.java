package com.kursbul.api.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** The extra fields of the provider's course list (admin hold, new applications) and the counts per status (doc 16). */
class CourseListBadgesTest extends ApplicationTestBase {

    private MvcResult fetch(Login who, String url) throws Exception {
        return mvc.perform(who == null ? get(url) : authed(get(url), who.token())).andReturn();
    }

    private String coursesUrl(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/courses";
    }

    private String body(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    private Object field(String list, String courseId, String field) {
        List<Object> found = JsonPath.read(list, "$.items[?(@.id=='" + courseId + "')]." + field);
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    @Test
    void listItemsCarryTheAdminHoldAndTheCountOfNewApplications() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        String a1 = applicationId(submit(plainUser(), childBody(c1, "Ece", "Yilmaz")));
        submit(plainUser(), childBody(c1, "Mert", "Kaya"));
        submit(plainUser(), childBody(c2, "Ada", "Demir"));

        String list = body(fetch(org.owner(), coursesUrl(org)), 200);
        assertThat(field(list, c1, "newApplicationCount")).isEqualTo(2);
        assertThat(field(list, c2, "newApplicationCount")).isEqualTo(1);
        assertThat(field(list, c1, "onAdminHold")).isEqualTo(false);
        assertThat(field(list, c1, "adminHoldNote")).isNull();
        assertThat(field(list, c1, "pendingJoinCount")).isEqualTo(0);

        // A manager opening an application marks it seen: the badge of that course drops by one, the other course is untouched.
        versionOf(org.staff(), org, a1);
        list = body(fetch(org.owner(), coursesUrl(org)), 200);
        assertThat(field(list, c1, "newApplicationCount")).isEqualTo(1);
        assertThat(field(list, c2, "newApplicationCount")).isEqualTo(1);

        // The admin hold (doc 23) shows on the row of that course only.
        jdbc.update("update course set admin_hold_at = now(), admin_hold_note = 'Hold note' where id = ?::uuid", c2);
        list = body(fetch(org.staff(), coursesUrl(org)), 200);
        assertThat(field(list, c2, "onAdminHold")).isEqualTo(true);
        assertThat(field(list, c2, "adminHoldNote")).isEqualTo("Hold note");
        assertThat(field(list, c1, "onAdminHold")).isEqualTo(false);
    }

    @Test
    void anotherProvidersApplicationsAreNotCounted() throws Exception {
        Org mine = org();
        Org other = org();
        String myCourse = course(mine, "SPORTS", null);
        String otherCourse = course(other, "SPORTS", null);
        submit(plainUser(), childBody(otherCourse, "Ece", "Yilmaz"));
        String list = body(fetch(mine.owner(), coursesUrl(mine)), 200);
        assertThat(field(list, myCourse, "newApplicationCount")).isEqualTo(0);
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- counts per status

    @Test
    void countsPerStatusHaveEveryStatusAndHonourTheTypeFilter() throws Exception {
        Org org = org();
        String url = coursesUrl(org) + "/counts";
        String empty = body(fetch(org.owner(), url), 200);
        assertThat(JsonPath.<Integer>read(empty, "$.total")).isZero();
        assertThat(JsonPath.<Integer>read(empty, "$.byStatus.DRAFT")).isZero();
        assertThat(JsonPath.<Integer>read(empty, "$.byStatus.PUBLISHED")).isZero();
        assertThat(JsonPath.<Integer>read(empty, "$.byStatus.ARCHIVED")).isZero();

        course(org, "SPORTS", null);
        String toArchive = course(org, "SPORTS", null);
        courseAction(org.owner(), org.providerId(), toArchive, "archive", 200);
        draft(org.owner(), org.providerId(), courseBody("EDUCATION", "Taslak " + newTag()));

        String all = body(fetch(org.staff(), url), 200);
        assertThat(JsonPath.<Integer>read(all, "$.total")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(all, "$.byStatus.PUBLISHED")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(all, "$.byStatus.ARCHIVED")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(all, "$.byStatus.DRAFT")).isEqualTo(1);

        String education = body(fetch(org.owner(), url + "?type=EDUCATION"), 200);
        assertThat(JsonPath.<Integer>read(education, "$.total")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(education, "$.byStatus.DRAFT")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(education, "$.byStatus.PUBLISHED")).isZero();
        // The numbers match the list the tabs belong to.
        assertThat(JsonPath.<Integer>read(body(fetch(org.owner(), coursesUrl(org) + "?status=PUBLISHED"), 200), "$.totalElements")).isEqualTo(1);
        assertThat(body(fetch(org.owner(), url + "?type=NOPE"), 400)).contains("code");
    }

    @Test
    void countsOfAnotherProviderAreRefusedAndOnlyOwnCoursesAreCounted() throws Exception {
        Org org = org();
        Org other = org();
        course(other, "SPORTS", null);
        String url = coursesUrl(org) + "/counts";
        assertThat(JsonPath.<Integer>read(body(fetch(org.owner(), url), 200), "$.total")).isZero();
        assertThat(JsonPath.<String>read(body(fetch(other.owner(), url), 403), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(JsonPath.<String>read(body(fetch(plainUser(), url), 403), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(fetch(null, url).getResponse().getStatus()).isEqualTo(401);
    }
}
