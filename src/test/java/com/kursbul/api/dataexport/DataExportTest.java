package com.kursbul.api.dataexport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** GET /accounts/{id}/data-export (KVKK, doc 17): everything the account owns as one JSON attachment, and nothing it must not see. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DataExportTest extends ApplicationTestBase {

    private Org org;
    private String sports;

    @BeforeEach
    void fixture() throws Exception {
        if (org == null) {
            org = org();
            sports = course(org, "SPORTS", null);
        }
    }

    private MvcResult export(Login who, String accountId) throws Exception {
        return mvc.perform(authed(get("/api/v1/accounts/" + accountId + "/data-export"), who.token())).andReturn();
    }

    @Test
    void exportsEverythingTheAccountOwnsAsAnAttachmentWithoutSecretsOrTheOtherSidesNames() throws Exception {
        Login u = plainUser();
        String support = "Uses a hearing aid in the left ear";
        String applicationId = applicationId(submit(u, sportsChildBody(sports, "Can", "Yilmaz", true, support)));
        String base = "/api/v1/accounts/" + u.accountId();
        String thread = read(mvc.perform(authed(postJson(base + "/conversations", toJson(Map.of("providerId", org.providerId(), "body", "Is there room?"))), u.token()))
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(authed(postJson("/api/v1/providers/" + org.providerId() + "/conversations/" + thread + "/messages", toJson(Map.of("body", "Yes, there is."))), org.owner().token()))
                .andReturn();
        mvc.perform(authed(postJson(base + "/reports", toJson(Map.of("targetType", "PROVIDER", "targetId", org.providerId(), "reason", "Wrong phone number"))), u.token()))
                .andReturn();
        mvc.perform(authed(MockMvcRequestBuilders.post(base + "/conversations/" + thread + "/block"), u.token())).andReturn();

        MvcResult r = export(u, u.accountId());
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        String today = LocalDate.now(ZoneId.of("Europe/Istanbul")).toString();
        assertThat(r.getResponse().getHeader("Content-Disposition")).contains("attachment").contains("kursbul-verilerim-" + today + ".json");
        assertThat(r.getResponse().getContentType()).startsWith("application/json");
        assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
        String body = r.getResponse().getContentAsString();

        assertThat(read(body, "$.formatVersion")).isEqualTo("1");
        assertThat(read(body, "$.account.id")).isEqualTo(u.accountId());
        assertThat(read(body, "$.account.email")).isEqualTo(u.email());
        assertThat(read(body, "$.account.language")).isEqualTo("TR");
        assertThat(read(body, "$.profile.firstName")).isEqualTo("Test");
        assertThat(read(body, "$.identities[0].provider")).isEqualTo("EMAIL_PASSWORD");
        // The application with the decrypted health text, the consents and the course as it was named.
        assertThat(read(body, "$.applications[0].id")).isEqualTo(applicationId);
        assertThat(read(body, "$.applications[0].applicant.firstName")).isEqualTo("Can");
        assertThat(read(body, "$.applications[0].health.supportNeedsText")).isEqualTo(support);
        assertThat(((List<?>) JsonPath.read(body, "$.consents"))).isNotEmpty();
        // Chat: the provider side shows the organisation's name only, never the manager's name or email.
        assertThat(read(body, "$.chatThreads[0].messages.length()")).isEqualTo("2");
        assertThat(read(body, "$.chatThreads[0].messages[1].side")).isEqualTo("PROVIDER");
        assertThat(read(body, "$.chatThreads[0].messages[1].senderName")).isEqualTo(read(body, "$.chatThreads[0].providerName"));
        assertThat(read(body, "$.reports[0].reason")).isEqualTo("Wrong phone number");
        assertThat(read(body, "$.blockedProviders[0].providerId")).isEqualTo(org.providerId());
        assertThat(read(body, "$.sessions.length()")).isNotEqualTo("0");
        assertThat(body).doesNotContain(org.owner().email()).doesNotContain(org.staff().email())
                .doesNotContain("password").doesNotContain("tokenHash").doesNotContain("refreshToken").doesNotContain("v1:");
        assertThat(jdbc.queryForObject("select password_hash from auth_identity where account_id = ?::uuid and method = 'EMAIL_PASSWORD'", String.class, u.accountId()))
                .satisfies(hash -> assertThat(body).doesNotContain(hash));
    }

    @Test
    void aProviderManagerGetsTheMembershipsWithRoleAndProviderNameOnly() throws Exception {
        MvcResult r = export(org.staff(), org.staff().accountId());
        String body = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(body, "$.providerMemberships[0].role")).isEqualTo("STAFF");
        assertThat(read(body, "$.providerMemberships[0].providerId")).isEqualTo(org.providerId());
        assertThat(read(body, "$.providerMemberships[0].providerName")).startsWith("Club ");
        assertThat(((Map<String, Object>) JsonPath.read(body, "$.providerMemberships[0]")).keySet()).containsExactlyInAnyOrder("providerId", "providerName", "role", "joinedAt");
    }

    @Test
    void theExportIsLoggedWithCountsOnlyAndLimitedToFivePerDay() throws Exception {
        Login u = plainUser();
        for (int i = 0; i < 5; i++) {
            assertThat(export(u, u.accountId()).getResponse().getStatus()).isEqualTo(200);
        }
        MvcResult sixth = export(u, u.accountId());
        assertThat(sixth.getResponse().getStatus()).isEqualTo(429);
        assertThat(sixth.getResponse().getHeader("Retry-After")).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from activity_log where action = 'ACCOUNT_DATA_EXPORTED' and subject_account_id = ?::uuid", Integer.class, u.accountId()))
                .isEqualTo(5);
        String details = jdbc.queryForObject("select details::text from activity_log where action = 'ACCOUNT_DATA_EXPORTED' and subject_account_id = ?::uuid limit 1",
                String.class, u.accountId());
        assertThat(details).doesNotContain("@").doesNotContain(u.email()).contains("applications");
    }

    @Test
    void onlyTheOwnerMayExport() throws Exception {
        Login a = plainUser();
        Login b = plainUser();
        Login admin = admin();
        assertThat(export(a, b.accountId()).getResponse().getStatus()).isEqualTo(403);
        assertThat(export(admin, b.accountId()).getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/accounts/" + a.accountId() + "/data-export")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
