package com.kursbul.api.student;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.MembershipTestBase;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.junit.jupiter.api.Test;

/** STUDENT_MANAGEMENT with the plan switch on (doc 30): STARTER cannot write, still reads; the application hooks run on every plan. */
class StudentPlanGateTest extends MembershipTestBase {

    private String url(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/students";
    }

    private int status(Login who, String method, String url, Object body) throws Exception {
        var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType("application/json").content(toJson(body));
        }
        return mvc.perform(authed(b, who.token())).andReturn().getResponse().getStatus();
    }

    private Map<String, Object> adult(String first) {
        return Map.of("firstName", first, "lastName", "Tester", "birthDate", birthYearsAgo(30));
    }

    @Test
    void freePeriodAndProMayWriteStarterMayOnlyRead() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month (the store free trial)
        assertThat(status(org.owner(), "POST", url(org), adult("Free"))).isEqualTo(201); // FREE_PERIOD
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        String id = read(mvc.perform(authed(MockMvcRequestBuilders
                .post(url(org)).contentType("application/json").content(toJson(adult("Pro"))), org.owner().token()))
                .andReturn().getResponse().getContentAsString(), "$.id");
        assertThat(id).isNotNull();

        // Downgrade: the membership ends, the provider is on STARTER rules (state NONE).
        jdbc.update("update provider_membership set status = 'EXPIRED' where provider_id = ?::uuid", org.providerId());
        assertThat(status(org.owner(), "GET", url(org), null)).isEqualTo(200);
        assertThat(status(org.staff(), "GET", url(org) + "/" + id, null)).isEqualTo(200);
        var r = mvc.perform(authed(MockMvcRequestBuilders.post(url(org))
                .contentType("application/json").content(toJson(adult("Blocked"))), org.owner().token())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        Map<String, Object> edit = new java.util.LinkedHashMap<>(adult("Edit"));
        edit.put("version", 0);
        assertThat(status(org.owner(), "PUT", url(org) + "/" + id, edit)).isEqualTo(403);
        assertThat(status(org.owner(), "POST", url(org) + "/" + id + "/status", Map.of("status", "PASSIVE"))).isEqualTo(403);
        assertThat(status(org.owner(), "DELETE", url(org) + "/" + id, null)).isEqualTo(403);
        assertThat(status(org.owner(), "POST", url(org) + "/" + id + "/enrolments", Map.of("courseId", java.util.UUID.randomUUID().toString()))).isEqualTo(403);
    }

    @Test
    void acceptingAnApplicationCreatesTheStudentEvenOnStarter() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month (the store free trial)
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        String app = applicationId(submit(user, childBody(course, "Star", "Ter")));
        endFreeMonth(org.providerId());
        giveMembership(org.providerId(), "STARTER", "ACTIVE", 10, null);
        act(org.owner(), org, app, "accept");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from course_enrolment where course_id = ?::uuid and end_date is null", Integer.class, course)).isEqualTo(1);
        assertThat(status(org.owner(), "GET", url(org), null)).isEqualTo(200);
    }
}
