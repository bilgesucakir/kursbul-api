package com.kursbul.api.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.MembershipTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * ATTENDANCE with the plan switch on (doc 32): PRO and the free period may write; after a downgrade (state NONE, STARTER rules) the reads and
 * the Excel export (EXPORT_EXCEL, which STARTER has) still work and the writes are 403 PLAN_FEATURE_NOT_INCLUDED.
 */
class AttendancePlanGateTest extends MembershipTestBase {

    private static final String NOON = "2026-03-10T12:30:15Z";

    private String url(Org org, String course) {
        return "/api/v1/providers/" + org.providerId() + "/courses/" + course + "/attendance";
    }

    private MvcResult call(Login who, String method, String url, Object body) throws Exception {
        var b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(toJson(body));
        }
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    private Map<String, Object> body(String heldAt, String studentId, boolean present) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("heldAt", heldAt);
        m.put("entries", List.of(Map.of("studentId", studentId, "present", present)));
        return m;
    }

    @Test
    void freePeriodAndProMayWriteStarterMayOnlyReadAndExport() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month (the store free trial)
        String course = course(org, "SPORTS", null);
        String student = read(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/students",
                Map.of("firstName", "Ece", "lastName", "Yilmaz", "birthDate", birthYearsAgo(30))).getResponse().getContentAsString(), "$.id");
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, source) values (gen_random_uuid(), ?::uuid, ?::uuid, '2026-01-01', 'MANUAL')",
                course, student);

        // Pro in its free month has the PRO entitlements.
        MvcResult created = call(org.owner(), "POST", url(org, course), body(NOON, student, true));
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(created.getResponse().getContentAsString(), "$.id");
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        assertThat(call(org.owner(), "POST", url(org, course), body("2026-03-10T13:00:00Z", student, false)).getResponse().getStatus()).isEqualTo(201);

        // Downgrade: the membership ends, the provider is on STARTER rules.
        jdbc.update("update provider_membership set status = 'EXPIRED' where provider_id = ?::uuid", org.providerId());
        assertThat(call(org.owner(), "GET", url(org, course), null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(org.staff(), "GET", url(org, course) + "/" + id, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(org.owner(), "GET", url(org, course) + "/roster?at=" + NOON, null).getResponse().getStatus()).isEqualTo(200);
        MvcResult export = call(org.owner(), "GET", url(org, course) + "/export?from=2026-03-10&acknowledgeKvkk=true", null);
        assertThat(export.getResponse().getStatus()).as(export.getResponse().getContentAsString()).isEqualTo(200);
        // The newer reads and the provider-wide export are reads too: open after a downgrade.
        String p = "/api/v1/providers/" + org.providerId();
        assertThat(call(org.owner(), "GET", url(org, course) + "/summary", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(org.owner(), "GET", url(org, course) + "?studentId=" + student, null).getResponse().getStatus()).isEqualTo(200);
        MvcResult studentView = call(org.staff(), "GET", p + "/students/" + student + "/attendance", null);
        assertThat(studentView.getResponse().getStatus()).as(studentView.getResponse().getContentAsString()).isEqualTo(200);
        MvcResult wide = call(org.owner(), "GET", p + "/attendance/export?from=2026-03-10&acknowledgeKvkk=true", null);
        assertThat(wide.getResponse().getStatus()).as(wide.getResponse().getContentAsString()).isEqualTo(200);

        MvcResult blocked = call(org.owner(), "POST", url(org, course), body("2026-03-10T14:00:00Z", student, true));
        assertThat(blocked.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(blocked.getResponse().getContentAsString(), "$.code")).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        Map<String, Object> edit = body(NOON, student, false);
        edit.put("version", 0);
        assertThat(call(org.owner(), "PUT", url(org, course) + "/" + id, edit).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(org.staff(), "DELETE", url(org, course) + "/" + id, null).getResponse().getStatus()).isEqualTo(403);
        // Nothing changed, and the data is still there.
        assertThat(jdbc.queryForObject("select count(*) from attendance_session where course_id = ?::uuid", Integer.class, course)).isEqualTo(2);
    }
}
