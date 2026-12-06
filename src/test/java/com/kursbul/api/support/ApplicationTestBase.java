package com.kursbul.api.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Helpers for the application tests (API step 6): a provider with a venue and published courses of the five kinds,
 * application bodies, and calls on both sides. Every name is fake (example.test addresses, invented names).
 */
public abstract class ApplicationTestBase extends SearchTestBase {

    /** The current health consent and guardian declaration versions; a test class that changes kursbul.legal.* overrides these. */
    protected String healthVersion() {
        return "2026-12-01";
    }

    protected String guardianVersion() {
        return "2026-12-01";
    }

    /** A provider with its owner, one STAFF member and a venue. */
    protected record Org(Login owner, Login staff, String providerId) {
    }

    protected Org org() throws Exception {
        Login owner = manager();
        Login staff = manager();
        String providerId = createProviderNamed(owner, "CLUB", "Club " + newTag());
        addMember(providerId, staff.accountId(), "STAFF");
        venue(owner, providerId, districtId(34, 0), 40.99, 29.03, true, true, null, "Test Sokak 1", "Main hall");
        return new Org(owner, staff, providerId);
    }

    /** Publishes a course of the type for the organisation; {@code tweak} may change the body first. */
    protected String course(Org org, String type, java.util.function.Consumer<Map<String, Object>> tweak) throws Exception {
        Map<String, Object> body = courseBody(type, "Kurs " + newTag());
        if (tweak != null) {
            tweak.accept(body);
        }
        return publish(org.owner(), org.providerId(), body);
    }

    protected static String birthYearsAgo(int years) {
        return LocalDate.now().minusYears(years).minusDays(40).toString();
    }

    /** A valid body for an adult applicant, "SELF" is not used: the applicant is a named relative. Tests change single fields. */
    protected Map<String, Object> adultBody(String courseId, String first, String last) {
        Map<String, Object> applicant = new LinkedHashMap<>();
        applicant.put("firstName", first);
        applicant.put("lastName", last);
        applicant.put("birthDate", birthYearsAgo(30));
        applicant.put("gender", "FEMALE");
        Map<String, Object> consents = new LinkedHashMap<>();
        consents.put("privacyNoticeVersion", privacyVersion());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("courseId", courseId);
        m.put("applicant", applicant);
        m.put("relationship", "OTHER");
        m.put("consents", consents);
        return m;
    }

    /** A valid body for a child (10 years old) with a guardian block and the guardian consent. */
    protected Map<String, Object> childBody(String courseId, String first, String last) {
        Map<String, Object> m = adultBody(courseId, first, last);
        applicant(m).put("birthDate", birthYearsAgo(10));
        m.put("relationship", "CHILD");
        Map<String, Object> guardian = new LinkedHashMap<>();
        guardian.put("firstName", "Guardian");
        guardian.put("lastName", "Parent");
        guardian.put("phone", "0532 123 45 67");
        guardian.put("relationship", "MOTHER");
        m.put("guardian", guardian);
        consents(m).put("guardianConsent", true);
        consents(m).put("guardianVersion", guardianVersion());
        return m;
    }

    /** A child body with the health block and its consent (sports). */
    protected Map<String, Object> sportsChildBody(String courseId, String first, String last, boolean supportNeeds, String supportText) {
        Map<String, Object> m = childBody(courseId, first, last);
        Map<String, Object> health = new LinkedHashMap<>();
        health.put("heightCm", 140);
        health.put("weightKg", 35.5);
        health.put("hasSupportNeeds", supportNeeds);
        if (supportText != null) {
            health.put("supportNeedsText", supportText);
        }
        m.put("health", health);
        consents(m).put("healthDataConsent", true);
        consents(m).put("healthConsentVersion", healthVersion());
        return m;
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> applicant(Map<String, Object> body) {
        return (Map<String, Object>) body.get("applicant");
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> consents(Map<String, Object> body) {
        return (Map<String, Object>) body.get("consents");
    }

    protected MvcResult submitRaw(Login who, Map<String, Object> body) throws Exception {
        return postAs(who, "/api/v1/accounts/" + who.accountId() + "/applications", toJson(body));
    }

    /** Submits (201 expected) and returns the response JSON. */
    protected String submit(Login who, Map<String, Object> body) throws Exception {
        MvcResult r = submitRaw(who, body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return r.getResponse().getContentAsString();
    }

    /** Submits and expects a refusal; returns the error code. */
    protected String refused(Login who, Map<String, Object> body, int status) throws Exception {
        MvcResult r = submitRaw(who, body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return read(r.getResponse().getContentAsString(), "$.code");
    }

    protected String applicationId(String json) {
        return read(json, "$.id");
    }

    // ---------------------------------------------------------------- provider side

    protected String providerBase(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/applications/";
    }

    protected MvcResult act(Login who, Org org, String applicationId, String action, String body) throws Exception {
        return postAs(who, providerBase(org) + applicationId + "/" + action, body);
    }

    protected int versionOf(Login who, Org org, String applicationId) throws Exception {
        String json = mvc.perform(authed(get(providerBase(org) + applicationId), who.token())).andReturn().getResponse().getContentAsString();
        return Integer.parseInt(read(json, "$.version"));
    }

    /** A provider action with the current version (200 expected); returns the response JSON. */
    protected String act(Login who, Org org, String applicationId, String action) throws Exception {
        MvcResult r = act(who, org, applicationId, action, "{\"version\":" + versionOf(who, org, applicationId) + "}");
        assertThat(r.getResponse().getStatus()).as(action + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    protected String actExpect(Login who, Org org, String applicationId, String action, int status) throws Exception {
        MvcResult r = act(who, org, applicationId, action, "{\"version\":" + versionOf(who, org, applicationId) + "}");
        assertThat(r.getResponse().getStatus()).as(action + " " + r.getResponse().getContentAsString()).isEqualTo(status);
        return read(r.getResponse().getContentAsString(), "$.code");
    }

    protected String tryoutBody(int version, String place) {
        return "{\"version\":" + version + ",\"tryoutAt\":\"" + java.time.Instant.now().plus(java.time.Duration.ofDays(7)) + "\",\"tryoutPlace\":\"" + place
                + "\",\"tryoutNotes\":\"Bring sports shoes\"}";
    }

    // ---------------------------------------------------------------- applicant side

    protected String accountBase(Login who) {
        return "/api/v1/accounts/" + who.accountId() + "/applications/";
    }

    protected String applicantGet(Login who, String applicationId) throws Exception {
        MvcResult r = mvc.perform(authed(get(accountBase(who) + applicationId), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    protected MvcResult applicantPost(Login who, String applicationId, String action) throws Exception {
        return postAs(who, accountBase(who) + applicationId + "/" + action, "");
    }

    protected static String random() {
        return UUID.randomUUID().toString();
    }
}
