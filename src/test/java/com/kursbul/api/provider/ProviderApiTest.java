package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.support.ProviderTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

class ProviderApiTest extends ProviderTestBase {

    private static String plus(String json, String fields) {
        return json.substring(0, json.length() - 1) + "," + fields + "}";
    }

    private void expect400(Login who, String body, String code) throws Exception {
        mvc.perform(authed(postJson("/api/v1/providers", body), who.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void managerCreatesProviderAndBecomesOwnerOnTheDefaultPlan() throws Exception {
        Login owner = manager();
        String body = plus(providerBody("CLUB", "Kadıköy Voleybol Kulübü"),
                "\"email\":\"Info@Club.Example\",\"website\":\"https://club.example/\",\"description\":\"<b>text</b>\","
                        + "\"socialLinks\":{\"Instagram\":\"https://instagram.com/club\"},\"ageMin\":6,\"ageMax\":18,"
                        + "\"keyPeople\":[{\"name\":\"Ayşe Yılmaz\",\"title\":\"Founder\",\"phone\":\"+90 212 123 45 67\"}]");
        mvc.perform(authed(postJson("/api/v1/providers", body), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.myRole").value("OWNER"))
                .andExpect(jsonPath("$.planCode").value("DEFAULT"))
                .andExpect(jsonPath("$.phone").value("+905321234567"))
                .andExpect(jsonPath("$.email").value("info@club.example"))
                .andExpect(jsonPath("$.socialLinks.instagram").value("https://instagram.com/club"))
                .andExpect(jsonPath("$.keyPeople[0].phone").value("+902121234567"))
                .andExpect(jsonPath("$.description").value("<b>text</b>")) // plain text, stored as given
                .andExpect(jsonPath("$.logoImageId").doesNotExist())
                .andExpect(jsonPath("$.version").value(0));
        assertThat(jdbc.queryForObject("select role from provider_member where account_id = ?::uuid", String.class, owner.accountId()))
                .isEqualTo("OWNER");
        assertThat(jdbc.queryForObject("select count(*) from plan_entitlement e join plan p on p.id = e.plan_id where p.code = 'DEFAULT' and e.enabled and e.limit_value is null",
                Integer.class)).isEqualTo(13);
    }

    @Test
    void onlyProviderManagersCanCreateAndOnlyOnce() throws Exception {
        Login user = plainUser();
        mvc.perform(authed(postJson("/api/v1/providers", providerBody("CLUB", "X")), user.token())).andExpect(status().isForbidden());
        Login admin = admin();
        mvc.perform(authed(postJson("/api/v1/providers", providerBody("CLUB", "X")), admin.token())).andExpect(status().isForbidden());

        Login owner = manager();
        createProvider(owner, "CLUB");
        mvc.perform(authed(postJson("/api/v1/providers", providerBody("CLUB", "Second")), owner.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_PROVIDER_MEMBER"));

        // Not verified: refused by the global gate.
        String email = uniqueEmail();
        register(email, PASSWORD);
        String unverified = read(login(email, PASSWORD).getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(authed(postJson("/api/v1/providers", providerBody("CLUB", "X")), unverified))
                .andExpect(status().isForbidden());
    }

    @Test
    void validationRules() throws Exception {
        Login m = manager();
        expect400(m, "{\"providerType\":\"CLUB\",\"name\":\"No contact\"}", "CONTACT_REQUIRED");
        expect400(m, "{\"providerType\":\"CLUB\",\"name\":\"No contact\",\"phone\":\" \",\"email\":\"\"}", "CONTACT_REQUIRED");
        expect400(m, plus(providerBody("CLUB", "X"), "\"website\":\"javascript:alert(1)\""), "INVALID_URL");
        expect400(m, plus(providerBody("CLUB", "X"), "\"website\":\"ftp://files.example/x\""), "INVALID_URL");
        expect400(m, plus(providerBody("CLUB", "X"), "\"website\":\"//evil.example\""), "INVALID_URL");
        expect400(m, plus(providerBody("CLUB", "X"), "\"website\":\"https://user:pw@club.example\""), "INVALID_URL");
        expect400(m, plus(providerBody("CLUB", "X"), "\"website\":\"not a url\""), "INVALID_URL");
        expect400(m, plus(providerBody("CLUB", "X"), "\"socialLinks\":{\"instagram\":\"data:text/html,x\"}"), "INVALID_URL");
        expect400(m, plus(providerBody("CLUB", "X"), "\"socialLinks\":{\"myspace\":\"https://x.example\"}"), "UNKNOWN_SOCIAL_LINK_KEY");
        expect400(m, "{\"providerType\":\"CLUB\",\"name\":\"X\",\"phone\":\"12345\"}", "INVALID_PHONE");
        expect400(m, "{\"providerType\":\"CLUB\",\"name\":\"X\",\"phone\":\"+44 20 7946 0958\"}", "INVALID_PHONE");
        expect400(m, plus(providerBody("CLUB", "X"), "\"ageMin\":15,\"ageMax\":8"), "INVALID_AGE_RANGE");
        expect400(m, plus(providerBody("CLUB", "X"), "\"ageMax\":200"), "VALIDATION_FAILED");
        expect400(m, plus(providerBody("CLUB", "X"), "\"email\":\"not-an-email\""), "VALIDATION_FAILED");
        expect400(m, "{\"providerType\":\"CLUB\",\"name\":\" \",\"phone\":\"05321234567\"}", "VALIDATION_FAILED");
        expect400(m, "{\"providerType\":\"CLUB\",\"name\":\"" + "a".repeat(151) + "\",\"phone\":\"05321234567\"}", "VALIDATION_FAILED");
        expect400(m, plus(providerBody("CLUB", "X"), "\"planId\":\"x\""), "INVALID_REQUEST"); // no mass assignment
        expect400(m, plus(providerBody("CLUB", "X"), "\"id\":\"00000000-0000-0000-0000-000000000001\""), "INVALID_REQUEST");
        // Disability rules
        expect400(m, plus(providerBody("CLUB", "X"), "\"worksWithDisabilities\":true"), "DISABILITY_APPROACH_REQUIRED");
        expect400(m, plus(providerBody("CLUB", "X"), "\"worksWithDisabilities\":true,\"disabilityApproach\":\"INCLUSIVE\""), "DISABILITY_TYPES_REQUIRED");
        expect400(m, plus(providerBody("CLUB", "X"), "\"worksWithDisabilities\":true,\"disabilityApproach\":\"BOTH\",\"disabilityTypes\":[\"VISUAL\",\"OTHER\"]"),
                "DISABILITY_OTHER_TEXT_REQUIRED");
        expect400(m, plus(providerBody("CLUB", "X"), "\"worksWithDisabilities\":false,\"disabilityApproach\":\"BOTH\""), "DISABILITY_INFO_INCONSISTENT");
        expect400(m, plus(providerBody("CLUB", "X"), "\"disabilityTypes\":[\"VISUAL\"]"), "DISABILITY_INFO_INCONSISTENT");
        // Key people only for clubs and schools
        String people = "\"keyPeople\":[{\"name\":\"A B\"}]";
        expect400(m, plus(providerBody("INDIVIDUAL", "X"), people), "KEY_PEOPLE_NOT_ALLOWED");
        expect400(m, plus(providerBody("MUNICIPALITY", "X"), people), "KEY_PEOPLE_NOT_ALLOWED");
        // Nothing was created by any of the failed requests.
        mvc.perform(authed(getReq("/api/v1/accounts/" + m.accountId() + "/provider"), m.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_PROVIDER"));
    }

    @Test
    void disabilityInfoAndSchoolKeyPeopleAreSaved() throws Exception {
        Login m = manager();
        String body = plus(providerBody("SCHOOL", "Müzik Okulu"),
                "\"worksWithDisabilities\":true,\"disabilityApproach\":\"BOTH\",\"disabilityTypes\":[\"VISUAL\",\"OTHER\",\"VISUAL\"],"
                        + "\"disabilityOtherText\":\"Dyslexia\",\"staffExperienceText\":\"Two trained coaches\","
                        + "\"keyPeople\":[{\"name\":\"B C\"},{\"name\":\"D E\",\"email\":\"D@E.EXAMPLE\"}]");
        mvc.perform(authed(postJson("/api/v1/providers", body), m.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.disabilityTypes[0]").value("VISUAL"))
                .andExpect(jsonPath("$.disabilityTypes[1]").value("OTHER"))
                .andExpect(jsonPath("$.disabilityTypes.length()").value(2))
                .andExpect(jsonPath("$.disabilityOtherText").value("Dyslexia"))
                .andExpect(jsonPath("$.keyPeople.length()").value(2))
                .andExpect(jsonPath("$.keyPeople[1].email").value("d@e.example"));
    }

    @Test
    void completenessDependsOnTheProviderType() throws Exception {
        Login club = manager();
        String clubJson = createProvider(club, "CLUB");
        String clubId = read(clubJson, "$.id");
        assertThat(read(clubJson, "$.completeness.complete")).isEqualTo("false");
        assertThat(read(clubJson, "$.completeness.missing[0]")).isEqualTo("PRIMARY_LOCATION");

        // A location that is not primary does not help.
        createLocation(club, clubId, false);
        mvc.perform(authed(getReq("/api/v1/providers/" + clubId), club.token()))
                .andExpect(jsonPath("$.completeness.complete").value(false));
        createLocation(club, clubId, true);
        mvc.perform(authed(getReq("/api/v1/providers/" + clubId), club.token()))
                .andExpect(jsonPath("$.completeness.complete").value(true))
                .andExpect(jsonPath("$.completeness.missing.length()").value(0));

        Login individual = manager();
        String indId = read(createProvider(individual, "INDIVIDUAL"), "$.id");
        mvc.perform(authed(getReq("/api/v1/providers/" + indId), individual.token()))
                .andExpect(jsonPath("$.completeness.complete").value(false))
                .andExpect(jsonPath("$.completeness.missing[0]").value("PRIMARY_LOCATION_OR_SERVICE_AREA"));
        mvc.perform(authed(putJson("/api/v1/providers/" + indId + "/service-areas", "{\"districtIds\":[" + districtId(34, 0) + "]}"), individual.token()))
                .andExpect(status().isOk());
        mvc.perform(authed(getReq("/api/v1/providers/" + indId), individual.token()))
                .andExpect(jsonPath("$.completeness.complete").value(true));

        Login municipality = manager();
        String munId = read(createProvider(municipality, "MUNICIPALITY"), "$.id");
        mvc.perform(authed(putJson("/api/v1/providers/" + munId + "/service-areas", "{\"districtIds\":[" + districtId(34, 0) + "]}"), municipality.token()))
                .andExpect(status().isOk());
        // A service area is not enough for a municipality.
        mvc.perform(authed(getReq("/api/v1/providers/" + munId), municipality.token()))
                .andExpect(jsonPath("$.completeness.missing[0]").value("PRIMARY_LOCATION"));
    }

    @Test
    void staffCanEditButNotDelete_andOutsidersAreRefused() throws Exception {
        Login owner = manager();
        String json = createProvider(owner, "CLUB");
        String id = read(json, "$.id");
        Login staff = manager();
        addMember(id, staff.accountId(), "STAFF");
        Login stranger = manager();
        String otherId = read(createProvider(stranger, "CLUB"), "$.id");
        Login user = plainUser();

        mvc.perform(authed(getReq("/api/v1/providers/" + id), staff.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.myRole").value("STAFF"));
        String put = plus(providerBody("CLUB", "Renamed"), "\"version\":0");
        // Staff may edit the provider (owner decision 2026-12-06), but not switch the owners' summary email, and not delete it.
        mvc.perform(authed(putJson("/api/v1/providers/" + id, plus(put, "\"monthlySummaryEmail\":false")), staff.token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OWNER_ONLY"));
        mvc.perform(authed(putJson("/api/v1/providers/" + id, put), staff.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed"));
        mvc.perform(authed(deleteJson("/api/v1/providers/" + id, json("password", PASSWORD)), staff.token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OWNER_ONLY"));
        mvc.perform(authed(post("/api/v1/providers/" + id + "/deletion-code"), staff.token())).andExpect(status().isForbidden());

        // Someone else's manager, a plain user and no token at all.
        mvc.perform(authed(getReq("/api/v1/providers/" + id), stranger.token())).andExpect(status().isForbidden());
        mvc.perform(authed(putJson("/api/v1/providers/" + id, put), stranger.token())).andExpect(status().isForbidden());
        mvc.perform(authed(getReq("/api/v1/providers/" + id), user.token())).andExpect(status().isForbidden());
        mvc.perform(getReq("/api/v1/providers/" + id)).andExpect(status().isUnauthorized());
        // A random id answers like a foreign one (403), so ids cannot be probed.
        mvc.perform(authed(getReq("/api/v1/providers/" + java.util.UUID.randomUUID()), owner.token())).andExpect(status().isForbidden());
        mvc.perform(authed(getReq("/api/v1/providers/" + otherId), owner.token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Account endpoint: self or admin only.
        mvc.perform(authed(getReq("/api/v1/accounts/" + owner.accountId() + "/provider"), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(authed(getReq("/api/v1/accounts/" + owner.accountId() + "/provider"), stranger.token())).andExpect(status().isForbidden());
        mvc.perform(authed(getReq("/api/v1/accounts/" + user.accountId() + "/provider"), user.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_PROVIDER"));
    }

    @Test
    void adminCanReadAndEditAnyProvider() throws Exception {
        Login owner = manager();
        String json = createProvider(owner, "CLUB");
        String id = read(json, "$.id");
        Login admin = admin();
        mvc.perform(authed(getReq("/api/v1/providers/" + id), admin.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.myRole").doesNotExist());
        mvc.perform(authed(putJson("/api/v1/providers/" + id, plus(providerBody("CLUB", "Edited by admin"), "\"version\":0")), admin.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Edited by admin")).andExpect(jsonPath("$.version").value(1));
        assertThat(jdbc.queryForObject("select actor_role from activity_log where provider_id = ?::uuid and action = 'PROVIDER_UPDATED'", String.class, id))
                .isEqualTo("ADMIN");
        mvc.perform(authed(getReq("/api/v1/accounts/" + owner.accountId() + "/provider"), admin.token())).andExpect(status().isOk());
    }

    @Test
    void fullUpdateReplacesFieldsAndUsesOptimisticLocking() throws Exception {
        Login owner = manager();
        String json = createProvider(owner, "CLUB");
        String id = read(json, "$.id");
        String url = "/api/v1/providers/" + id;

        String update = plus(providerBody("SCHOOL", "New name"),
                "\"version\":0,\"worksWithDisabilities\":true,\"disabilityApproach\":\"INCLUSIVE\",\"disabilityTypes\":[\"HEARING\"],"
                        + "\"keyPeople\":[{\"name\":\"K P\"}]");
        mvc.perform(authed(putJson(url, update), owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.providerType").value("SCHOOL"))
                .andExpect(jsonPath("$.disabilityTypes[0]").value("HEARING"))
                .andExpect(jsonPath("$.keyPeople[0].name").value("K P"));

        // The same (now stale) version again: refused, nothing changes.
        mvc.perform(authed(putJson(url, plus(providerBody("SCHOOL", "Lost update"), "\"version\":0")), owner.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_VERSION"));
        mvc.perform(authed(putJson(url, providerBody("SCHOOL", "No version")), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VERSION_REQUIRED"));
        mvc.perform(authed(getReq(url), owner.token())).andExpect(jsonPath("$.name").value("New name"));

        // Full replace: the disability info and the key people disappear when they are left out; only child lists change, still a new version.
        String second = plus(providerBody("SCHOOL", "New name"), "\"version\":1");
        mvc.perform(authed(putJson(url, second), owner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.disabilityTypes.length()").value(0))
                .andExpect(jsonPath("$.keyPeople.length()").value(0))
                .andExpect(jsonPath("$.worksWithDisabilities").doesNotExist());
        // Changing the type to one that has no key people is fine once the list is empty.
        mvc.perform(authed(putJson(url, plus(providerBody("INDIVIDUAL", "New name"), "\"version\":2")), owner.token()))
                .andExpect(status().isOk());
        mvc.perform(authed(putJson(url, plus(plus(providerBody("INDIVIDUAL", "New name"), "\"version\":3"), "\"keyPeople\":[{\"name\":\"X Y\"}]")), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("KEY_PEOPLE_NOT_ALLOWED"));
    }

    @Test
    void deleteProviderWithPasswordRemovesItAndEverythingUnderIt() throws Exception {
        Login owner = manager();
        String id = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = read(createLocation(owner, id, true), "$.id");
        Login staff = manager();
        addMember(id, staff.accountId(), "STAFF");
        mvc.perform(authed(putJson("/api/v1/providers/" + id + "/service-areas", "{\"districtIds\":[" + districtId(34, 0) + "]}"), owner.token()))
                .andExpect(status().isOk());
        String url = "/api/v1/providers/" + id;

        mvc.perform(authed(deleteJson(url, "{}"), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REAUTHENTICATION_REQUIRED"));
        mvc.perform(authed(deleteJson(url, json("password", "WrongPassword123")), owner.token()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REAUTHENTICATION_FAILED"));
        assertThat(count("provider", id)).isEqualTo(1);

        mvc.perform(authed(deleteJson(url, json("password", PASSWORD)), owner.token())).andExpect(status().isNoContent());

        assertThat(count("provider", id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from location where id = ?::uuid", Integer.class, locationId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from location_accessibility where location_id = ?::uuid", Integer.class, locationId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from provider_member where provider_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from provider_service_area where provider_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from activity_log where provider_id = ?::uuid", Integer.class, id)).isZero();
        // The accounts stay, and the owner can open a new provider now (Q-DM5).
        assertThat(jdbc.queryForObject("select count(*) from account where id in (?::uuid, ?::uuid)", Integer.class, owner.accountId(), staff.accountId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from activity_log where action = 'PROVIDER_DELETED' and target_id = ?::uuid and actor_account_id = ?::uuid",
                Integer.class, id, owner.accountId())).isEqualTo(1);
        mvc.perform(authed(getReq(url), owner.token())).andExpect(status().isForbidden());
        createProvider(owner, "INDIVIDUAL");
    }

    @Test
    void deleteProviderWithEmailCodeForAccountsWithoutPassword() throws Exception {
        Login owner = manager();
        String id = read(createProvider(owner, "CLUB"), "$.id");
        String url = "/api/v1/providers/" + id;
        // With a password the code route is closed.
        mvc.perform(authed(post(url + "/deletion-code"), owner.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PASSWORD_REAUTH_REQUIRED"));

        jdbc.update("delete from auth_identity where account_id = ?::uuid and method = 'EMAIL_PASSWORD'", owner.accountId());
        mvc.perform(authed(deleteJson(url, json("password", PASSWORD)), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REAUTHENTICATION_REQUIRED"));
        mvc.perform(authed(post(url + "/deletion-code"), owner.token())).andExpect(status().isAccepted());
        String code = mail.lastCode(owner.email(), OneTimeCodePurpose.DELETE_PROVIDER).orElseThrow();
        String wrong = code.equals("000000") ? "111111" : "000000";
        mvc.perform(authed(deleteJson(url, json("code", wrong)), owner.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OR_EXPIRED_CODE"));
        assertThat(count("provider", id)).isEqualTo(1);
        mvc.perform(authed(deleteJson(url, json("code", code)), owner.token())).andExpect(status().isNoContent());
        assertThat(count("provider", id)).isZero();
    }

    @Test
    void soleOwnerStillCannotDeleteTheAccountUntilTheProviderIsGone() throws Exception {
        Login owner = manager();
        String id = read(createProvider(owner, "CLUB"), "$.id");
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + owner.accountId(), json("password", PASSWORD)), owner.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOLE_PROVIDER_OWNER"));
        mvc.perform(authed(deleteJson("/api/v1/providers/" + id, json("password", PASSWORD)), owner.token())).andExpect(status().isNoContent());
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + owner.accountId(), json("password", PASSWORD)), owner.token()))
                .andExpect(status().isNoContent());
    }

    @Test
    void activityLogHasEntriesWithoutPersonalValues() throws Exception {
        Login owner = manager();
        String body = plus(providerBody("CLUB", "Secret Club Name"), "\"email\":\"private@club.example\",\"description\":\"Private description\"");
        String json = postAs(owner, "/api/v1/providers", body).getResponse().getContentAsString();
        String id = read(json, "$.id");
        mvc.perform(authed(putJson("/api/v1/providers/" + id, plus(providerBody("CLUB", "Renamed Secret Club"), "\"version\":0,\"email\":\"private2@club.example\"")), owner.token()))
                .andExpect(status().isOk());
        String locationId = read(createLocation(owner, id, true), "$.id");
        mvc.perform(authed(delete("/api/v1/providers/" + id + "/locations/" + locationId), owner.token())).andExpect(status().isNoContent());

        List<Map<String, Object>> rows = jdbc.queryForList("select action, actor_role, details::text as details, target_type from activity_log where provider_id = ?::uuid order by id", id);
        assertThat(rows).extracting(r -> r.get("action")).containsExactly("PROVIDER_CREATED", "PROVIDER_UPDATED", "LOCATION_CREATED", "LOCATION_DELETED");
        assertThat(rows).extracting(r -> r.get("actor_role")).containsOnly("OWNER");
        String all = rows.toString();
        for (String personal : List.of("private", "Secret", "Renamed", "5321234567", "Test Sokak", "club.example")) {
            assertThat(all).doesNotContain(personal);
        }
        assertThat(rows.get(1).get("details").toString()).contains("name", "email");
    }

    private int count(String table, String id) {
        return jdbc.queryForObject("select count(*) from " + table + " where id = ?::uuid", Integer.class, id);
    }
}
