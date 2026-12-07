package com.kursbul.api.student;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.ApplicationTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers of the student tests (doc 30): calls on /providers/{id}/students and bodies. All names are invented. */
abstract class StudentTestBase extends ApplicationTestBase {

    protected String studentsUrl(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/students";
    }

    protected MvcResult call(Login who, String method, String url, Object body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body instanceof String s ? s : toJson(body));
        }
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    protected String ok(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    protected String code(MvcResult r, int status) throws Exception {
        return read(ok(r, status), "$.code");
    }

    /** An adult student body (30 years old, no guardian). */
    protected Map<String, Object> adultStudent(String first, String last) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", first);
        m.put("lastName", last);
        m.put("birthDate", birthYearsAgo(30));
        m.put("gender", "FEMALE");
        return m;
    }

    /** A 10 year old with a guardian (phone). */
    protected Map<String, Object> childStudent(String first, String last) {
        Map<String, Object> m = adultStudent(first, last);
        m.put("birthDate", birthYearsAgo(10));
        m.put("guardianFirstName", "Guardian");
        m.put("guardianLastName", "Parent");
        m.put("guardianPhone", "0532 123 45 67");
        m.put("guardianRelationship", "MOTHER");
        return m;
    }

    protected String createStudent(Login who, Org org, Map<String, Object> body) throws Exception {
        return ok(call(who, "POST", studentsUrl(org), body), 201);
    }

    protected String getStudent(Login who, Org org, String studentId) throws Exception {
        return ok(call(who, "GET", studentsUrl(org) + "/" + studentId, null), 200);
    }

    protected int openEnrolments(String courseId) {
        return jdbc.queryForObject("select count(*) from course_enrolment where course_id = ?::uuid and end_date is null", Integer.class, courseId);
    }

    protected List<String> actions(String providerId) {
        return jdbc.queryForList("select action from activity_log where provider_id = ?::uuid order by id", String.class, providerId);
    }
}
