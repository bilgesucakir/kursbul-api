package com.kursbul.api.dues;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers of the dues tests (doc 33): paid courses, students and enrolments with exact dates, calls on /courses/{id}/dues. All names are invented. */
abstract class DuesTestBase extends ApplicationTestBase {

    protected String url(Org org, String courseId) {
        return "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/dues";
    }

    protected String studentsUrl(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/students";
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

    /** A decimal from a JSON answer, compared by value. */
    protected static BigDecimal dec(String json, String path) {
        return new BigDecimal(String.valueOf((Object) JsonPath.read(json, path)));
    }

    protected static <T> List<T> list(String json, String path) {
        return JsonPath.read(json, path);
    }

    // ---------------------------------------------------------------- courses

    /** A published SPORTS course with a price and a billing period (MONTHLY, YEARLY, PER_TERM, PER_SESSION, ONE_TIME). */
    protected String paid(Org org, String billing, String price) throws Exception {
        return course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("ageMin", 5);
            b.put("ageMax", 80);
            b.put("priceAmount", new BigDecimal(price));
            b.put("billingPeriod", billing);
        });
    }

    /** A paid course with an İndirim (PERCENT or AMOUNT) that ends on {@code endsAt} (null = no end). */
    protected String paidWithDiscount(Org org, String billing, String price, String type, int value, String endsAt) throws Exception {
        return course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("ageMin", 5);
            b.put("ageMax", 80);
            b.put("priceAmount", new BigDecimal(price));
            b.put("billingPeriod", billing);
            b.put("discountType", type);
            b.put("discountValue", value);
            if (endsAt != null) {
                b.put("discountEndsAt", endsAt);
            }
        });
    }

    // ---------------------------------------------------------------- students and enrolments

    /** A manual adult student of the kurum; returns its id. */
    protected String student(Login who, Org org, String first, String last) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", first);
        m.put("lastName", last);
        m.put("birthDate", birthYearsAgo(30));
        m.put("gender", "FEMALE");
        return read(ok(call(who, "POST", studentsUrl(org), m), 201), "$.id");
    }

    /** An enrolment with exact dates (end null = open) inserted directly; returns its id. */
    protected String enrol(String studentId, String courseId, String start, String end) {
        return enrol(studentId, courseId, start, end, null, null);
    }

    protected String enrol(String studentId, String courseId, String start, String end, String firstDues, String personalAmount) {
        String id = java.util.UUID.randomUUID().toString();
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, end_date, source, first_dues_period_start, personal_amount) "
                + "values (?::uuid, ?::uuid, ?::uuid, ?::date, ?::date, 'MANUAL', ?::date, ?::numeric)", id, courseId, studentId, start, end, firstDues,
                personalAmount);
        return id;
    }

    // ---------------------------------------------------------------- requests

    /** A record request body: student, period (may be null), amount (may be null), paid on 2026-11-02. */
    protected Map<String, Object> rec(String studentId, String period, String amount) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("studentId", studentId);
        if (period != null) {
            m.put("period", period);
        }
        if (amount != null) {
            m.put("amount", new BigDecimal(amount));
        }
        m.put("paidOn", "2026-11-02");
        return m;
    }

    protected String record(Login who, Org org, String course, Map<String, Object> body) throws Exception {
        return ok(call(who, "POST", url(org, course), body), 201);
    }

    protected List<String> actions(String providerId) {
        return jdbc.queryForList("select action from activity_log where provider_id = ?::uuid order by id", String.class, providerId);
    }

    protected int duesCount(String courseId, String status) {
        return jdbc.queryForObject("select count(*) from dues_payment where course_id = ?::uuid and status = ?", Integer.class, courseId, status);
    }

    /** The ids of the not-recorded students of a course for a period, sorted as the API sorts them. */
    protected List<String> notRecordedNames(Login who, Org org, String course, String period) throws Exception {
        String json = ok(call(who, "GET", url(org, course) + (period == null ? "" : "?period=" + period), null), 200);
        return list(json, "$.notRecorded[*].firstName");
    }
}
