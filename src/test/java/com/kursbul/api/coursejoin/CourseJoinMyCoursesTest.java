package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Kurslarım with enrolments (doc 19, doc 31 section 4): open enrolments of linked students are listed next to accepted applications. */
class CourseJoinMyCoursesTest extends CourseJoinTestBase {

    private String mine(Login who) throws Exception {
        return ok(call(who, "GET", "/api/v1/accounts/" + who.accountId() + "/courses", null), 200);
    }

    private List<String> courseIds(String json) {
        return JsonPath.read(json, "$.items[*].courseId");
    }

    @Test
    void anAcceptedJoinAppearsAndAnEndedEnrolmentDoesNot() throws Exception {
        Org org = org();
        String course = course(org, "ART", null);
        Login user = plainUser();
        String id = join(user, childJoin(enableCode(org, course), "Ece", "Yilmaz"));
        assertThat(read(mine(user), "$.totalElements")).isEqualTo("0"); // pending: not yet

        String studentId = read(accept(org.owner(), org, id, null), "$.studentId");
        String json = mine(user);
        assertThat(read(json, "$.totalElements")).isEqualTo("1");
        assertThat(read(json, "$.items[0].courseId")).isEqualTo(course);
        assertThat(read(json, "$.items[0].source")).isEqualTo("ENROLMENT");
        assertThat(read(json, "$.items[0].providerId")).isEqualTo(org.providerId());
        assertThat(read(json, "$.items[0].studentId")).isEqualTo(studentId);
        assertThat(read(json, "$.items[0].applicantFirstName")).isEqualTo("Ece");
        assertThat(JsonPath.<Object>read(json, "$.items[0].applicationId")).isNull();
        assertThat(read(json, "$.items[0].startDate")).isNotBlank();

        jdbc.update("update course_enrolment set end_date = start_date where course_id = ?::uuid and student_id = ?::uuid", course, studentId);
        assertThat(read(mine(user), "$.totalElements")).isEqualTo("0");
    }

    @Test
    void aHandEnrolledLinkedStudentAppearsAndAnotherAccountsStudentNever() throws Exception {
        Org org = org();
        String first = course(org, "ART", null);
        String second = course(org, "ART", null);
        Login user = plainUser();
        String studentId = read(accept(org.owner(), org, join(user, childJoin(enableCode(org, first), "Mert", "Kaya")), null), "$.studentId");
        ok(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/students/" + studentId + "/enrolments", Map.of("courseId", second)), 201);

        String json = mine(user);
        assertThat(read(json, "$.totalElements")).isEqualTo("2");
        assertThat(courseIds(json)).containsExactlyInAnyOrder(first, second);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].source")).containsOnly("ENROLMENT");
        // Paging over the merged list keeps the envelope.
        String page = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/courses?page=1&size=1", null), 200);
        assertThat(read(page, "$.totalElements")).isEqualTo("2");
        assertThat(read(page, "$.totalPages")).isEqualTo("2");
        assertThat(JsonPath.<List<?>>read(page, "$.items")).hasSize(1);

        Login stranger = plainUser();
        assertThat(read(mine(stranger), "$.totalElements")).isEqualTo("0");
        ok(call(stranger, "GET", "/api/v1/accounts/" + user.accountId() + "/courses", null), 403);
    }

    @Test
    void anAcceptedApplicationWithItsEnrolmentAppearsOnce() throws Exception {
        Org org = org();
        String course = course(org, "ART", null);
        Login parent = plainUser();
        String app = applicationId(submit(parent, childBody(course, "Elif", "Demir")));
        act(org.owner(), org, app, "accept");
        assertThat(jdbc.queryForObject("select count(*) from course_enrolment where application_id = ?::uuid and end_date is null", Integer.class, app)).isEqualTo(1);

        String json = mine(parent);
        assertThat(read(json, "$.totalElements")).isEqualTo("1");
        assertThat(read(json, "$.items[0].source")).isEqualTo("APPLICATION");
        assertThat(read(json, "$.items[0].applicationId")).isEqualTo(app);

        // The same person enrolled by hand before the acceptance (no application link) is not listed twice either.
        jdbc.update("update course_enrolment set application_id = null where application_id = ?::uuid", app);
        assertThat(read(mine(parent), "$.totalElements")).isEqualTo("1");
    }
}
