package com.kursbul.api.coursespace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** The member side of yoklama and aidat (doc 20): {@code GET /accounts/{id}/courses/{courseId}/attendance} and {@code .../dues}. All names are invented. */
class MemberCourseDataTest extends ApplicationTestBase {

    private static final ZoneId TR = ZoneId.of("Europe/Istanbul");

    private MvcResult fetch(Login who, String accountId, String courseId, String what) throws Exception {
        return mvc.perform(authed(MockMvcRequestBuilders.get("/api/v1/accounts/" + accountId + "/courses/" + courseId + "/" + what), who.token())).andReturn();
    }

    private String ok(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    private String paidCourse(Org org, String billing) throws Exception {
        return course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("ageMin", 5);
            b.put("ageMax", 80);
            b.put("priceAmount", new java.math.BigDecimal("500"));
            b.put("billingPeriod", billing);
        });
    }

    private String student(Org org, String first, String last) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", first);
        m.put("lastName", last);
        m.put("birthDate", birthYearsAgo(30));
        m.put("gender", "FEMALE");
        return read(ok(mvc.perform(authed(post("/api/v1/providers/" + org.providerId() + "/students").contentType(MediaType.APPLICATION_JSON).content(toJson(m)), org.owner().token()))
                .andReturn(), 201), "$.id");
    }

    private void enrol(String studentId, String courseId, String start) {
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, source) values (?::uuid, ?::uuid, ?::uuid, ?::date, 'MANUAL')",
                UUID.randomUUID().toString(), courseId, studentId, start);
    }

    private void link(String studentId, Login user) {
        jdbc.update("update student set linked_account_id = ?::uuid where id = ?::uuid", user.accountId(), studentId);
    }

    private void paid(String studentId, String courseId, String periodStart) {
        jdbc.update("insert into dues_payment (id, course_id, student_id, billing_period, period_start, amount, prefill_amount, different_amount_entered, paid_on, status) "
                + "values (?::uuid, ?::uuid, ?::uuid, 'MONTHLY', ?::date, 500, 500, false, ?::date, 'RECORDED')",
                UUID.randomUUID().toString(), courseId, studentId, periodStart, periodStart);
    }

    private void session(String courseId, ZonedDateTime at, Map<String, Boolean> marks) {
        String id = UUID.randomUUID().toString();
        jdbc.update("insert into attendance_session (id, course_id, held_at) values (?::uuid, ?::uuid, ?::timestamptz)", id, courseId, at.toOffsetDateTime().toString());
        marks.forEach((student, present) -> jdbc.update("insert into attendance_entry (session_id, student_id, present) values (?::uuid, ?::uuid, ?)", id, student, present));
    }

    @Test
    void aMemberSeesOnlyTheirOwnStudentsAttendanceNewestFirst() throws Exception {
        Org org = org();
        String course = paidCourse(org, "MONTHLY");
        Login user = plainUser();
        Login stranger = plainUser();
        String mine = student(org, "Ece", "Demir");
        String other = student(org, "Mert", "Kaya");
        enrol(mine, course, "2026-01-01");
        enrol(other, course, "2026-01-01");
        link(mine, user);
        ZonedDateTime day = ZonedDateTime.now(TR).minusDays(10).withHour(18).withMinute(30).withSecond(0).withNano(0);
        session(course, day, Map.of(mine, true, other, false));
        session(course, day.plusDays(3), Map.of(mine, false, other, false));
        session(course, day.plusDays(6), Map.of(mine, true, other, true));

        String json = ok(fetch(user, user.accountId(), course, "attendance"), 200);
        assertThat(read(json, "$.courseId")).isEqualTo(course);
        assertThat(JsonPath.<List<?>>read(json, "$.students")).hasSize(1);
        assertThat(read(json, "$.students[0].studentId")).isEqualTo(mine);
        assertThat(read(json, "$.students[0].firstName")).isEqualTo("Ece");
        assertThat(read(json, "$.students[0].summary.sessionCount")).isEqualTo("3");
        assertThat(read(json, "$.students[0].summary.presentCount")).isEqualTo("2");
        assertThat(read(json, "$.students[0].summary.absentCount")).isEqualTo("1");
        assertThat(JsonPath.<List<Boolean>>read(json, "$.students[0].sessions[*].present")).containsExactly(true, false, true);
        assertThat(read(json, "$.students[0].sessions[0].heldDate")).isEqualTo(day.plusDays(6).toLocalDate().toString());
        assertThat(read(json, "$.students[0].sessions[0].heldTime")).startsWith("18:30");
        assertThat(json).doesNotContain(other).doesNotContain("Mert");

        String capped = ok(mvc.perform(authed(MockMvcRequestBuilders.get("/api/v1/accounts/" + user.accountId() + "/courses/" + course + "/attendance?size=1"), user.token())).andReturn(), 200);
        assertThat(JsonPath.<List<?>>read(capped, "$.students[0].sessions")).hasSize(1);
        assertThat(read(capped, "$.students[0].summary.sessionCount")).isEqualTo("3");

        // Another account is no member (404 like a missing course); someone else's account id in the path is 403.
        assertThat(read(ok(fetch(stranger, stranger.accountId(), course, "attendance"), 404), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        ok(fetch(stranger, user.accountId(), course, "attendance"), 403);
    }

    @Test
    void noYoklamaGivesAnEmptySessionList() throws Exception {
        Org org = org();
        String course = paidCourse(org, "MONTHLY");
        Login user = plainUser();
        String mine = student(org, "Ece", "Demir");
        enrol(mine, course, "2026-01-01");
        link(mine, user);
        String json = ok(fetch(user, user.accountId(), course, "attendance"), 200);
        assertThat(read(json, "$.students[0].summary.sessionCount")).isEqualTo("0");
        assertThat(JsonPath.<List<?>>read(json, "$.students[0].sessions")).isEmpty();
    }

    @Test
    void duesShowPastPaymentsAndThePeriodsStillToPay() throws Exception {
        Org org = org();
        String course = paidCourse(org, "MONTHLY");
        Login user = plainUser();
        Login stranger = plainUser();
        String mine = student(org, "Ece", "Demir");
        String other = student(org, "Mert", "Kaya");
        LocalDate thisMonth = LocalDate.now(TR).withDayOfMonth(1);
        enrol(mine, course, thisMonth.minusMonths(3).toString());
        enrol(other, course, thisMonth.minusMonths(3).toString());
        link(mine, user);
        paid(mine, course, thisMonth.minusMonths(3).toString());
        paid(mine, course, thisMonth.minusMonths(2).toString());
        paid(other, course, thisMonth.minusMonths(3).toString());

        String json = ok(fetch(user, user.accountId(), course, "dues"), 200);
        assertThat(read(json, "$.billingPeriod")).isEqualTo("MONTHLY");
        assertThat(read(json, "$.courseFree")).isEqualTo("false");
        assertThat(read(json, "$.reminder.enabled")).isEqualTo("false");
        assertThat(JsonPath.<List<?>>read(json, "$.students")).hasSize(1);
        assertThat(read(json, "$.students[0].studentId")).isEqualTo(mine);
        assertThat(JsonPath.<List<String>>read(json, "$.students[0].payments[*].periodStart"))
                .containsExactly(thisMonth.minusMonths(2).toString(), thisMonth.minusMonths(3).toString());
        assertThat(read(json, "$.students[0].paidUntil")).isEqualTo(thisMonth.minusMonths(1).minusDays(1).toString());
        // Still to pay: last month (overdue) and this month, the same periods the kurum's "paid until" view counts.
        assertThat(JsonPath.<List<String>>read(json, "$.students[0].due[*].periodStart")).containsExactly(thisMonth.minusMonths(1).toString(), thisMonth.toString());
        assertThat(read(json, "$.students[0].due[0].overdue")).isEqualTo("true");
        assertThat(new java.math.BigDecimal(String.valueOf((Object) JsonPath.read(json, "$.students[0].due[0].amount")))).isEqualByComparingTo("500");
        assertThat(json).doesNotContain(other).doesNotContain("Mert");

        assertThat(read(ok(fetch(stranger, stranger.accountId(), course, "dues"), 404), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        ok(fetch(stranger, user.accountId(), course, "dues"), 403);
    }

    @Test
    void aCourseWithoutAidatHasNoDueRows() throws Exception {
        Org org = org();
        String course = course(org, "ART", null);
        Login user = plainUser();
        String mine = student(org, "Ece", "Demir");
        enrol(mine, course, "2026-01-01");
        link(mine, user);
        String json = ok(fetch(user, user.accountId(), course, "dues"), 200);
        assertThat(read(json, "$.courseFree")).isEqualTo("true");
        assertThat(JsonPath.<List<?>>read(json, "$.students[0].due")).isEmpty();
        assertThat(JsonPath.<List<?>>read(json, "$.students[0].payments")).isEmpty();
    }
}
