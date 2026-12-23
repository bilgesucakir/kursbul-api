package com.kursbul.api.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.MembershipTestBase;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

/**
 * EQUIPMENT with the plan switch on (doc 34): PRO and the free period may write; after a downgrade (membership ended, STARTER rules) the reads, the
 * history, the template and the Excel export still work and every write, also the upload check and confirm, is 403 PLAN_FEATURE_NOT_INCLUDED.
 */
class EquipmentPlanGateTest extends MembershipTestBase {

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
        String url = p + "/equipment";
        String student = read(call(org.owner(), "POST", p + "/students",
                Map.of("firstName", "Ece", "lastName", "Yilmaz", "birthDate", birthYearsAgo(30))).getResponse().getContentAsString(), "$.id");

        // Pro in its free month has the PRO entitlements.
        MvcResult created = call(org.owner(), "POST", url, Map.of("name", "Forma", "quantity", 10));
        assertThat(status(created)).as(created.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(created.getResponse().getContentAsString(), "$.id");
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        MvcResult loan = call(org.owner(), "POST", url + "/" + id + "/loans", Map.of("returnable", true, "students", List.of(Map.of("studentId", student, "quantity", 2))));
        assertThat(status(loan)).as(loan.getResponse().getContentAsString()).isEqualTo(201);
        String loanId = read(loan.getResponse().getContentAsString(), "$.loans[0].id");
        MvcResult csvCheck = upload(org, "a.csv", "Malzeme tipi;Adet\nTop;3\n");
        assertThat(status(csvCheck)).as(csvCheck.getResponse().getContentAsString()).isEqualTo(200);
        String token = read(csvCheck.getResponse().getContentAsString(), "$.checkToken");

        // Downgrade: the membership ends, the provider is on STARTER rules.
        jdbc.update("update provider_membership set status = 'EXPIRED' where provider_id = ?::uuid", org.providerId());
        assertThat(status(call(org.owner(), "GET", url, null))).isEqualTo(200);
        assertThat(status(call(org.staff(), "GET", url + "/" + id, null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", url + "/" + id + "/history", null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", url + "/" + id + "/loans", null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", url + "/overdue", null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", p + "/students/" + student + "/equipment", null))).isEqualTo(200);
        assertThat(status(call(org.owner(), "GET", url + "/import/template", null))).isEqualTo(200);
        MvcResult export = call(org.owner(), "GET", url + "/export?acknowledgeKvkk=true", null);
        assertThat(status(export)).as(export.getResponse().getContentAsString()).isEqualTo(200);

        // Every write is refused with the plan code.
        List<MvcResult> blocked = List.of(
                call(org.owner(), "POST", url, Map.of("name", "Top", "quantity", 1)),
                call(org.owner(), "PUT", url + "/" + id, Map.of("version", 0, "name", "Forma 2")),
                call(org.owner(), "DELETE", url + "/" + id, null),
                call(org.owner(), "POST", url + "/" + id + "/increase", Map.of("quantity", 1)),
                call(org.owner(), "POST", url + "/" + id + "/adjustments", Map.of("delta", -1, "reason", "LOST")),
                call(org.owner(), "POST", url + "/" + id + "/loans", Map.of("returnable", true, "students", List.of(Map.of("studentId", student, "quantity", 1)))),
                call(org.owner(), "POST", url + "/" + id + "/loans/course", Map.of("courseId", id, "quantity", 1, "returnable", true)),
                call(org.staff(), "POST", url + "/" + id + "/loans/" + loanId + "/return", Map.of("quantity", 1, "condition", "SAGLAM")),
                call(org.owner(), "POST", url + "/import/confirm",
                        Map.of("checkToken", token, "rows", List.of(Map.of("line", 2, "name", "Top", "quantity", 3, "skip", false)))),
                upload(org, "a.csv", "Malzeme tipi;Adet\nTop;3\n"));
        for (MvcResult r : blocked) {
            assertThat(status(r)).as(r.getRequest().getRequestURI()).isEqualTo(403);
            assertThat(code(r)).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        }
        // Nothing changed, and the data is still there.
        assertThat(jdbc.queryForObject("select count(*) from equipment_item where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select total_quantity from equipment_item where id = ?::uuid", Integer.class, id)).isEqualTo(10);
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where item_id = ?::uuid", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select returned_quantity from equipment_loan where id = ?::uuid", Integer.class, loanId)).isZero();
    }

    private MvcResult upload(Org org, String name, String csv) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", name, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        return mvc.perform(multipart("/api/v1/providers/" + org.providerId() + "/equipment/import/check").file(file)
                .header("Authorization", "Bearer " + org.owner().token())).andReturn();
    }
}
