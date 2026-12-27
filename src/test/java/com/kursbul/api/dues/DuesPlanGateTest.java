package com.kursbul.api.dues;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.MembershipTestBase;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * DUES with the plan switch on (doc 33): PRO and the free period may write; after a downgrade (membership ended, STARTER rules) the reads, the
 * history, the totals and the Excel export (EXPORT_EXCEL, which STARTER has) still work and every write is 403 PLAN_FEATURE_NOT_INCLUDED.
 */
class DuesPlanGateTest extends MembershipTestBase {

    private MvcResult call(Login who, String method, String url, Object body) throws Exception {
        var b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(toJson(body));
        }
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private String code(MvcResult r) throws Exception {
        return read(r.getResponse().getContentAsString(), "$.code");
    }

    @Test
    void freePeriodAndProMayWriteStarterMayOnlyReadAndExport() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month (the store free trial)
        String p = "/api/v1/providers/" + org.providerId();
        String course = course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("priceAmount", new BigDecimal("100"));
            b.put("billingPeriod", "MONTHLY");
            b.put("ageMin", 5);
            b.put("ageMax", 80);
        });
        String url = p + "/courses/" + course + "/dues";
        String student = read(call(org.owner(), "POST", p + "/students",
                Map.of("firstName", "Ece", "lastName", "Yilmaz", "birthDate", birthYearsAgo(30))).getResponse().getContentAsString(), "$.id");
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, source) values (gen_random_uuid(), ?::uuid, ?::uuid, '2026-01-01', 'MANUAL')",
                course, student);

        // Pro in its free month has the PRO entitlements.
        MvcResult created = call(org.owner(), "POST", url, Map.of("studentId", student, "period", "2026-03-01", "paidOn", "2026-03-10"));
        assertThat(status(created)).as(created.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(created.getResponse().getContentAsString(), "$.id");
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        assertThat(status(call(org.owner(), "POST", url, Map.of("studentId", student, "period", "2026-04-01", "paidOn", "2026-04-10")))).isEqualTo(201);

        // Downgrade: the membership ends, the provider is on STARTER rules.
        jdbc.update("update provider_membership set status = 'EXPIRED' where provider_id = ?::uuid", org.providerId());
        assertThat(status(call(org.owner(), "GET", url + "?period=2026-03-01", null))).isEqualTo(200);
        assertThat(status(call(org.staff(), "GET", url + "/" + id, null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", p + "/students/" + student + "/dues", null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", p + "/dues/totals", null))).isEqualTo(200);
        assertThat(status(call(org.staff(), "GET", p + "/dues/records", null))).isEqualTo(200);
        assertThat(status(call(org.staff(), "GET", p + "/dues/status", null))).isEqualTo(200); // the paid-until view is a read too
        MvcResult export = call(org.owner(), "GET", url + "/export?from=2026-03-10&acknowledgeKvkk=true", null);
        assertThat(status(export)).as(export.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", p + "/dues/export?from=2026-03-10&acknowledgeKvkk=true", null))).isEqualTo(200);

        // Every write is refused with the plan code.
        List<MvcResult> blocked = List.of(
                call(org.owner(), "POST", url, Map.of("studentId", student, "period", "2026-05-01", "paidOn", "2026-05-10")),
                call(org.owner(), "POST", url + "/bulk", Map.of("studentIds", List.of(student), "period", "2026-05-01")),
                call(org.owner(), "POST", url + "/multi-period", Map.of("studentId", student, "periods", List.of("2026-05-01"))),
                call(org.owner(), "PUT", url + "/" + id, Map.of("version", 0, "amount", new BigDecimal("90"), "paidOn", "2026-03-10")),
                call(org.staff(), "POST", url + "/" + id + "/cancel", Map.of("version", 0, "reason", "x")));
        for (MvcResult r : blocked) {
            assertThat(status(r)).isEqualTo(403);
            assertThat(code(r)).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        }
        // Nothing changed, and the data is still there.
        assertThat(jdbc.queryForObject("select count(*) from dues_payment where course_id = ?::uuid and status = 'RECORDED'", Integer.class, course)).isEqualTo(2);
    }
}
