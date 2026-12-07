package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.ApplicationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers of the course join tests (doc 31): codes, joins on both sides, bodies. All names are invented. */
abstract class CourseJoinTestBase extends ApplicationTestBase {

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

    protected String errorCode(MvcResult r, int status) throws Exception {
        return read(ok(r, status), "$.code");
    }

    // ---------------------------------------------------------------- urls

    protected String codeUrl(Org org, String courseId) {
        return "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/join-code";
    }

    protected String providerJoins(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/course-joins";
    }

    protected String myJoins(Login who) {
        return "/api/v1/accounts/" + who.accountId() + "/course-joins";
    }

    // ---------------------------------------------------------------- codes

    protected static String inDays(int days) {
        return Instant.now().plus(Duration.ofDays(days)).toString();
    }

    /** Creates (or changes) the code of the course for ten days and returns the code. */
    protected String enableCode(Org org, String courseId) throws Exception {
        return read(ok(call(org.owner(), "PUT", codeUrl(org, courseId), Map.of("expiresAt", inDays(10))), 200), "$.code");
    }

    protected MvcResult lookup(Login who, String code) throws Exception {
        return call(who, "POST", myJoins(who) + "/lookup", Map.of("code", code));
    }

    // ---------------------------------------------------------------- joins

    /** A join body for an adult student of 30 (no guardian). */
    protected Map<String, Object> adultJoin(String code, String first, String last) {
        Map<String, Object> student = new LinkedHashMap<>();
        student.put("firstName", first);
        student.put("lastName", last);
        student.put("birthDate", birthYearsAgo(30));
        student.put("gender", "FEMALE");
        Map<String, Object> consents = new LinkedHashMap<>();
        consents.put("privacyNoticeVersion", privacyVersion());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("student", student);
        m.put("consents", consents);
        return m;
    }

    /** A join body for a child of 10: the guardian block and the guardian consent. */
    protected Map<String, Object> childJoin(String code, String first, String last) {
        Map<String, Object> m = adultJoin(code, first, last);
        student(m).put("birthDate", birthYearsAgo(10));
        Map<String, Object> guardian = new LinkedHashMap<>();
        guardian.put("firstName", "Guardian");
        guardian.put("lastName", "Parent");
        guardian.put("phone", "0532 123 45 67");
        guardian.put("relationship", "MOTHER");
        m.put("guardian", guardian);
        joinConsents(m).put("guardianConsent", true);
        joinConsents(m).put("guardianVersion", guardianVersion());
        return m;
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> student(Map<String, Object> body) {
        return (Map<String, Object>) body.get("student");
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> joinConsents(Map<String, Object> body) {
        return (Map<String, Object>) body.get("consents");
    }

    protected MvcResult joinRaw(Login who, Map<String, Object> body) throws Exception {
        return call(who, "POST", myJoins(who), body);
    }

    /** Joins (201 expected) and returns the join id. */
    protected String join(Login who, Map<String, Object> body) throws Exception {
        return read(ok(joinRaw(who, body), 201), "$.id");
    }

    protected String joinStatus(Login who, String joinId) throws Exception {
        return read(ok(call(who, "GET", myJoins(who) + "/" + joinId, null), 200), "$.status");
    }

    protected String accept(Login by, Org org, String joinId, String studentId) throws Exception {
        return ok(call(by, "POST", providerJoins(org) + "/" + joinId + "/accept", studentId == null ? null : Map.of("studentId", studentId)), 200);
    }

    protected int openEnrolments(String courseId) {
        return jdbc.queryForObject("select count(*) from course_enrolment where course_id = ?::uuid and end_date is null", Integer.class, courseId);
    }

    protected List<String> actions(String providerId) {
        return jdbc.queryForList("select action from activity_log where provider_id = ?::uuid order by id", String.class, providerId);
    }

    protected int notifications(String accountId, String type) {
        return jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and type = ?", Integer.class, accountId, type);
    }
}
