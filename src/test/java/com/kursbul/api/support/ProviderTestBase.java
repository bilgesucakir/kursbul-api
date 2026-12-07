package com.kursbul.api.support;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import java.util.UUID;
import org.springframework.test.web.servlet.MvcResult;

/** Helpers for the provider API tests: accounts of every kind, provider and location bodies, direct membership setup. */
public abstract class ProviderTestBase extends AuthTestBase {

    /** A logged-in, verified account. */
    protected record Login(String accountId, String token, String email) {
    }

    /** The current text versions (application.yml default). A test class that changes kursbul.legal.* overrides these. */
    protected String termsVersion() {
        return "2026-12-01";
    }

    protected String privacyVersion() {
        return "2026-12-01";
    }

    protected Login registerAs(String email, String accountType) throws Exception {
        String body = json("email", email, "password", PASSWORD, "firstName", "Test", "lastName", "Person",
                "birthDate", "1990-05-17", "accountType", accountType,
                "acceptedTermsVersion", termsVersion(), "acceptedPrivacyVersion", privacyVersion());
        mvc.perform(postJson("/api/v1/auth/register", body)).andExpect(status().isAccepted());
        String first = login(email, PASSWORD).getResponse().getContentAsString();
        String id = read(first, "$.accountId");
        String code = mail.lastCode(email, OneTimeCodePurpose.VERIFY_EMAIL).orElseThrow();
        mvc.perform(authed(postJson("/api/v1/accounts/" + id + "/email-verification/confirm", json("code", code)), read(first, "$.accessToken")))
                .andExpect(status().isNoContent());
        String second = login(email, PASSWORD).getResponse().getContentAsString();
        return new Login(id, read(second, "$.accessToken"), email);
    }

    protected Login manager() throws Exception {
        return registerAs(uniqueEmail(), "PROVIDER_MANAGER");
    }

    protected Login plainUser() throws Exception {
        return registerAs(uniqueEmail(), "USER");
    }

    /** The Base32 secrets of the admins enrolled by {@link #admin()}, by account id (a test may need them to sign in again). */
    protected static final java.util.Map<String, String> TWO_FACTOR_SECRETS = new java.util.concurrent.ConcurrentHashMap<>();

    /** A verified admin with two-factor switched on (the admin routes need it, doc 23). The token is the one from before the role flip. */
    protected Login admin() throws Exception {
        Login l = registerAs(uniqueEmail(), "USER");
        // The role is read from the database on every request, so flipping the type is enough.
        jdbc.update("update account set account_type = 'ADMIN' where id = ?::uuid", l.accountId());
        enrolTwoFactor(l);
        return l;
    }

    /** Enrols an admin through the API (start, then confirm with the first code); returns the recovery codes shown once. */
    protected java.util.List<String> enrolTwoFactor(Login admin) throws Exception {
        String base = "/api/v1/accounts/" + admin.accountId() + "/two-factor";
        MvcResult start = postAs(admin, base + "/enrolment", "{}");
        org.junit.jupiter.api.Assertions.assertEquals(201, start.getResponse().getStatus(), start.getResponse().getContentAsString());
        String secret = read(start.getResponse().getContentAsString(), "$.secret");
        TWO_FACTOR_SECRETS.put(admin.accountId(), secret);
        MvcResult confirm = postAs(admin, base + "/confirm", json("code", currentCode(secret)));
        org.junit.jupiter.api.Assertions.assertEquals(200, confirm.getResponse().getStatus(), confirm.getResponse().getContentAsString());
        return com.jayway.jsonpath.JsonPath.read(confirm.getResponse().getContentAsString(), "$.recoveryCodes");
    }

    /** The code the authenticator app shows now for this Base32 secret. */
    protected static String currentCode(String base32Secret) {
        return com.kursbul.api.util.auth.Totp.code(com.kursbul.api.util.auth.Totp.fromBase32(base32Secret),
                com.kursbul.api.util.auth.Totp.stepOf(java.time.Instant.now()));
    }

    /** A code that is accepted now: forgets the newest used step first, as if time had passed (a test cannot wait 30 seconds). */
    protected String freshCode(Login admin) {
        jdbc.update("update admin_two_factor set last_used_step = 0 where account_id = ?::uuid", admin.accountId());
        return currentCode(TWO_FACTOR_SECRETS.get(admin.accountId()));
    }

    /** Minimal valid provider body. */
    protected static String providerBody(String type, String name) {
        return "{\"providerType\":\"" + type + "\",\"name\":\"" + name + "\",\"phone\":\"0532 123 45 67\"}";
    }

    protected MvcResult postAs(Login who, String url, String body) throws Exception {
        return mvc.perform(authed(postJson(url, body), who.token())).andReturn();
    }

    /** Creates a provider (201 expected) and returns its JSON. */
    protected String createProvider(Login owner, String type) throws Exception {
        MvcResult r = postAs(owner, "/api/v1/providers", providerBody(type, "Test " + type + " " + UUID.randomUUID()));
        org.junit.jupiter.api.Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return r.getResponse().getContentAsString();
    }

    /** Puts an existing account into a provider with a role, bypassing the invitation flow. */
    protected void addMember(String providerId, String accountId, String role) {
        jdbc.update("insert into provider_member (provider_id, account_id, role) values (?::uuid, ?::uuid, ?)", providerId, accountId, role);
    }

    protected int districtId(int plateCode, int index) {
        return jdbc.queryForObject("select d.id from district d join city c on c.id = d.city_id where c.plate_code = ? order by d.id limit 1 offset ?",
                Integer.class, plateCode, index);
    }

    protected static final String ALL_ANSWERS = "{\"STEP_FREE_ACCESS\":true,\"LIFT_OR_SINGLE_FLOOR\":false,\"ACCESSIBLE_TOILET\":true,"
            + "\"ACCESSIBLE_CHANGING_ROOM\":false,\"ACCESSIBLE_PARKING\":true}";

    /** Latitude of the district centre (a pin there is always accepted); the old test point when the district has no centre. */
    protected double centreLat(int districtId) {
        return jdbc.queryForList("select st_y(centroid::geometry) from district where id = ? and centroid is not null", Double.class, districtId)
                .stream().findFirst().orElse(36.9);
    }

    protected double centreLng(int districtId) {
        return jdbc.queryForList("select st_x(centroid::geometry) from district where id = ? and centroid is not null", Double.class, districtId)
                .stream().findFirst().orElse(30.7);
    }

    /** A neighbourhood of the district: the place is mandatory down to the neighbourhood. */
    protected int anyNeighborhoodIn(int districtId) {
        return jdbc.queryForList("select id from neighborhood where district_id = ? order by id limit 1", Integer.class, districtId).stream().findFirst().orElse(1);
    }

    protected String locationBody(int districtId, double lat, double lon, boolean primary, String accessibilityJson, Integer version) {
        return "{" + (version == null ? "" : "\"version\":" + version + ",") + "\"label\":\"Main hall\",\"addressLine\":\"Test Sokak 1\","
                + "\"districtId\":" + districtId + ",\"neighborhoodId\":" + anyNeighborhoodIn(districtId) + ",\"latitude\":" + lat + ",\"longitude\":" + lon + ",\"primary\":" + primary
                + (accessibilityJson == null ? "" : ",\"accessibility\":" + accessibilityJson) + "}";
    }

    protected String createLocation(Login owner, String providerId, boolean primary) throws Exception {
        MvcResult r = postAs(owner, "/api/v1/providers/" + providerId + "/locations",
                locationBody(districtId(34, 0), 40.99, 29.03, primary, ALL_ANSWERS, null));
        org.junit.jupiter.api.Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return r.getResponse().getContentAsString();
    }
}
