package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.MembershipTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** STUDENT_MANAGEMENT with the plan switch on (doc 31): the code and the answers are writes; reading and the user's side are never gated. */
class CourseJoinPlanGateTest extends MembershipTestBase {

    private MvcResult call(Login who, String method, String url, Object body) throws Exception {
        var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType("application/json").content(toJson(body));
        }
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    private int status(Login who, String method, String url, Object body) throws Exception {
        return call(who, method, url, body).getResponse().getStatus();
    }

    private String codeUrl(Org org, String course) {
        return "/api/v1/providers/" + org.providerId() + "/courses/" + course + "/join-code";
    }

    private Map<String, Object> joinBody(String code) {
        return Map.of("code", code,
                "student", Map.of("firstName", "Ada", "lastName", "Demir", "birthDate", birthYearsAgo(30), "gender", "FEMALE"),
                "consents", Map.of("privacyNoticeVersion", privacyVersion()));
    }

    @Test
    void starterCannotWriteTheCodeOrAnswerButStillReadsAndTheUserCanStillJoin() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month (the store free trial)
        String course = course(org, "SPORTS", b -> {
            b.put("ageMin", 18);
            b.put("ageMax", 60);
        });
        String joins = "/api/v1/providers/" + org.providerId() + "/course-joins";

        // Pro in its free month: the code works.
        String expiresAt = java.time.Instant.now().plus(java.time.Duration.ofDays(10)).toString();
        String code = read(call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", expiresAt)).getResponse().getContentAsString(), "$.code");
        Login user = plainUser();
        String joinId = read(call(user, "POST", "/api/v1/accounts/" + user.accountId() + "/course-joins", joinBody(code)).getResponse().getContentAsString(), "$.id");
        assertThat(joinId).isNotNull();

        // The free month ends and there is no membership: STARTER rules.
        endFreeMonth(org.providerId());
        MvcResult put = call(org.owner(), "PUT", codeUrl(org, course), Map.of("expiresAt", expiresAt));
        assertThat(put.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(put.getResponse().getContentAsString(), "$.code")).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        assertThat(status(org.owner(), "POST", codeUrl(org, course) + "/renew", null)).isEqualTo(403);
        assertThat(status(org.staff(), "POST", joins + "/" + joinId + "/accept", null)).isEqualTo(403);
        assertThat(status(org.owner(), "POST", joins + "/" + joinId + "/reject", null)).isEqualTo(403);

        // Reads are never gated (the code, the list, the detail, the badge).
        assertThat(status(org.owner(), "GET", codeUrl(org, course), null)).isEqualTo(200);
        assertThat(status(org.staff(), "GET", joins, null)).isEqualTo(200);
        assertThat(status(org.staff(), "GET", joins + "/" + joinId, null)).isEqualTo(200);
        assertThat(status(org.staff(), "GET", joins + "/count", null)).isEqualTo(200);
        // Nobody could accept a new join, so the code stops taking new ones: the one generic 404 (doc 31). The user may still withdraw.
        Login second = plainUser();
        MvcResult lookup = call(second, "POST", "/api/v1/accounts/" + second.accountId() + "/course-joins/lookup", Map.of("code", code));
        assertThat(lookup.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(lookup.getResponse().getContentAsString(), "$.code")).isEqualTo("JOIN_CODE_NOT_FOUND");
        assertThat(status(second, "POST", "/api/v1/accounts/" + second.accountId() + "/course-joins", joinBody(code))).isEqualTo(404);
        assertThat(status(user, "POST", "/api/v1/accounts/" + user.accountId() + "/course-joins/" + joinId + "/withdraw", null)).isEqualTo(200);

        // A PRO membership brings the writes (and the code) back.
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        assertThat(status(second, "POST", "/api/v1/accounts/" + second.accountId() + "/course-joins/lookup", Map.of("code", code))).isEqualTo(200);
        assertThat(status(org.owner(), "POST", codeUrl(org, course) + "/renew", null)).isEqualTo(200);
        assertThat(status(org.owner(), "POST", joins + "/" + UUID.randomUUID() + "/reject", null)).isEqualTo(404);
    }
}
