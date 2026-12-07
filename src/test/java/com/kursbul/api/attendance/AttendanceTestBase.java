package com.kursbul.api.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.ApplicationTestBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers of the yoklama tests (doc 32): calls on /providers/{id}/courses/{id}/attendance, students and enrolments with exact dates. All names are invented. */
abstract class AttendanceTestBase extends ApplicationTestBase {

    /** A day in the past; 12:30:15Z is 15:30:15 on the Turkish clock. */
    protected static final String DAY = "2026-03-10";
    protected static final String NOON = "2026-03-10T12:30:15Z";

    protected String url(Org org, String courseId) {
        return "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/attendance";
    }

    protected MvcResult call(Login who, String method, String url, Object body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body instanceof String s ? s : toJson(body));
        }
        return mvc.perform(authed(b, who == null ? null : who.token())).andReturn();
    }

    protected String ok(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    protected String code(MvcResult r, int status) throws Exception {
        return read(ok(r, status), "$.code");
    }

    /** A manual adult student of the kurum; returns its id. */
    protected String student(Login who, Org org, String first, String last) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", first);
        m.put("lastName", last);
        m.put("birthDate", birthYearsAgo(30));
        m.put("gender", "FEMALE");
        return read(ok(call(who, "POST", "/api/v1/providers/" + org.providerId() + "/students", m), 201), "$.id");
    }

    /** An enrolment with exact dates (end null = open), inserted directly. */
    protected void enrol(String studentId, String courseId, String start, String end) {
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, end_date, source) "
                + "values (gen_random_uuid(), ?::uuid, ?::uuid, ?::date, ?::date, 'MANUAL')", courseId, studentId, start, end);
    }

    protected Map<String, Object> entry(String studentId, boolean present, String note) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("studentId", studentId);
        m.put("present", present);
        if (note != null) {
            m.put("note", note);
        }
        return m;
    }

    protected Map<String, Object> body(String heldAt, Map<String, Object>... entries) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("heldAt", heldAt);
        m.put("entries", new ArrayList<>(List.of(entries)));
        return m;
    }

    protected List<String> actions(String providerId) {
        return jdbc.queryForList("select action from activity_log where provider_id = ?::uuid order by id", String.class, providerId);
    }

    protected int entryCount(String sessionId) {
        return jdbc.queryForObject("select count(*) from attendance_entry where session_id = ?::uuid", Integer.class, sessionId);
    }
}
