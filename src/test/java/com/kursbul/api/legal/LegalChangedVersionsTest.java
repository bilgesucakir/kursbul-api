package com.kursbul.api.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.kursbul.api.support.ApplicationTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The legal versions are not the defaults here, and every text has a different one, so a mix-up between the texts
 * shows. Covers: the configured values in the versions answer, only current versions on sign-up and applications, each
 * consent row with its own version, {@code legalUpdateRequired}, and withdrawing the health data consent (docs/26).
 */
@TestPropertySource(properties = {
        "kursbul.legal.terms-version=2026-12-02",
        "kursbul.legal.privacy-version=2026-12-03",
        "kursbul.legal.health-consent-version=2026-12-04",
        "kursbul.legal.guardian-version=2026-12-05",
        "kursbul.legal.cookies-version=2026-12-06",
        "kursbul.legal.base-url=https://legal.example.test"})
class LegalChangedVersionsTest extends ApplicationTestBase {

    private static final String TERMS = "2026-12-02";
    private static final String PRIVACY = "2026-12-03";
    private static final String HEALTH = "2026-12-04";
    private static final String GUARDIAN = "2026-12-05";
    private static final String OLD = "2026-12-01";

    @Override
    protected String termsVersion() {
        return TERMS;
    }

    @Override
    protected String privacyVersion() {
        return PRIVACY;
    }

    @Override
    protected String healthVersion() {
        return HEALTH;
    }

    @Override
    protected String guardianVersion() {
        return GUARDIAN;
    }

    // ---------------------------------------------------------------- versions, sign-up, accept again

    @Test
    void theVersionsAnswerHoldsTheConfiguredValues() throws Exception {
        mvc.perform(getReq("/api/v1/legal/versions"))
                .andExpect(st().isOk())
                .andExpect(jsonPath("$.terms.version").value(TERMS))
                .andExpect(jsonPath("$.privacy.version").value(PRIVACY))
                .andExpect(jsonPath("$.healthConsent.version").value(HEALTH))
                .andExpect(jsonPath("$.guardian.version").value(GUARDIAN))
                .andExpect(jsonPath("$.cookies.version").value("2026-12-06"))
                .andExpect(jsonPath("$.terms.urlTr").value("https://legal.example.test/yasal/kullanim-kosullari"))
                .andExpect(jsonPath("$.cookies.urlEn").value("https://legal.example.test/en/legal/cookie-policy"));
    }

    @Test
    void signUpWithTheOldDefaultVersionsIsRefused() throws Exception {
        String body = json("email", uniqueEmail(), "password", PASSWORD, "firstName", "Test", "lastName", "Person", "birthDate", "1990-05-17",
                "accountType", "USER", "acceptedTermsVersion", OLD, "acceptedPrivacyVersion", OLD);
        mvc.perform(postJson("/api/v1/auth/register", body)).andExpect(st().isBadRequest())
                .andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"));
        // The terms version in the privacy field is not the privacy version either.
        String swapped = json("email", uniqueEmail(), "password", PASSWORD, "firstName", "Test", "lastName", "Person", "birthDate", "1990-05-17",
                "accountType", "USER", "acceptedTermsVersion", TERMS, "acceptedPrivacyVersion", TERMS);
        mvc.perform(postJson("/api/v1/auth/register", swapped)).andExpect(st().isBadRequest())
                .andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"));
    }

    @Test
    void legalUpdateRequiredIsTrueForOldVersionsAndFalseAfterAcceptingAgain() throws Exception {
        Login user = plainUser();
        String account = "/api/v1/accounts/" + user.accountId();
        assertThat(read(getAs(user, account), "$.legalUpdateRequired")).isEqualTo("false");
        assertThat(read(getAs(user, account), "$.acceptedTermsVersion")).isEqualTo(TERMS);

        // The configured terms version "changed" after this account signed up: its newest rows are older.
        jdbc.update("update consent_record set text_version = ? where account_id = ?::uuid and consent_type = 'TERMS'", OLD, user.accountId());
        String stale = getAs(user, account);
        assertThat(read(stale, "$.legalUpdateRequired")).isEqualTo("true");
        assertThat(read(stale, "$.acceptedTermsVersion")).isEqualTo(OLD);
        assertThat(read(stale, "$.acceptedPrivacyVersion")).isEqualTo(PRIVACY);

        // The API does not block anything meanwhile.
        mvc.perform(authed(get("/api/v1/accounts/" + user.accountId() + "/applications"), user.token())).andExpect(st().isOk());

        // An old version cannot be accepted, the current ones can.
        mvc.perform(authed(postJson(account + "/consents", json("termsVersion", OLD, "privacyVersion", PRIVACY)), user.token()))
                .andExpect(st().isBadRequest()).andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"));
        mvc.perform(authed(postJson(account + "/consents", json("termsVersion", TERMS, "privacyVersion", PRIVACY)), user.token()))
                .andExpect(st().isNoContent());
        String fresh = getAs(user, account);
        assertThat(read(fresh, "$.legalUpdateRequired")).isEqualTo("false");
        assertThat(read(fresh, "$.acceptedTermsVersion")).isEqualTo(TERMS);
        // The old rows stay as history: two from sign-up, two new ones.
        assertThat(jdbc.queryForList("select text_version from consent_record where account_id = ?::uuid and consent_type = 'TERMS' order by given_at, id",
                String.class, user.accountId())).containsExactly(OLD, TERMS);
        // The activity log holds the two versions and nothing else.
        assertThat(jdbc.queryForObject("select details::text from activity_log where subject_account_id = ?::uuid and action = 'ACCOUNT_LEGAL_ACCEPTED'",
                String.class, user.accountId())).contains(TERMS).contains(PRIVACY).doesNotContain("email");
    }

    @Test
    void anAccountWithoutAnyTermsRowNeedsTheUpdate() throws Exception {
        Login user = plainUser();
        jdbc.update("delete from consent_record where account_id = ?::uuid and consent_type = 'PRIVACY_NOTICE'", user.accountId());
        String json = getAs(user, "/api/v1/accounts/" + user.accountId());
        assertThat(read(json, "$.legalUpdateRequired")).isEqualTo("true");
        assertThat(json).contains("\"acceptedPrivacyVersion\":null");
    }

    // ---------------------------------------------------------------- applications

    @Test
    void anApplicationNeedsTheCurrentVersionOfEveryTextItSends() throws Exception {
        Org org = org();
        String sports = course(org, "SPORTS", null);
        Login parent = plainUser();
        String name = "Lale";

        // Privacy notice: always required and current.
        String anyAge = course(org, "ART", b -> {
            b.put("ageMin", 3);
            b.put("ageMax", 90);
        });
        Map<String, Object> adult = adultBody(anyAge, name, "Bir");
        consents(adult).put("privacyNoticeVersion", OLD);
        assertThat(refusedWith(parent, adult, "LEGAL_VERSION_OUTDATED")).contains("privacy notice");
        consents(adult).put("privacyNoticeVersion", TERMS);
        assertThat(refusedWith(parent, adult, "LEGAL_VERSION_OUTDATED")).contains("privacy notice");

        // Health block: healthConsentVersion required, and the health one (not the privacy one).
        Map<String, Object> health = sportsChildBody(sports, name, "Iki", false, null);
        consents(health).remove("healthConsentVersion");
        refusedWith(parent, health, "VERSION_REQUIRED");
        consents(health).put("healthConsentVersion", "");
        refusedWith(parent, health, "VERSION_REQUIRED");
        consents(health).put("healthConsentVersion", PRIVACY);
        assertThat(refusedWith(parent, health, "LEGAL_VERSION_OUTDATED")).contains("health data consent");
        consents(health).put("healthConsentVersion", HEALTH);

        // Under 18: guardianVersion required, and the guardian one.
        consents(health).remove("guardianVersion");
        refusedWith(parent, health, "VERSION_REQUIRED");
        consents(health).put("guardianVersion", HEALTH);
        assertThat(refusedWith(parent, health, "LEGAL_VERSION_OUTDATED")).contains("guardian declaration");
        consents(health).put("guardianVersion", GUARDIAN);

        // Everything current: 201, and every row stores the version of its own text.
        String id = applicationId(submit(parent, health));
        assertThat(versionsOf(id)).containsExactlyInAnyOrderEntriesOf(Map.of("PRIVACY_NOTICE", PRIVACY, "HEALTH_DATA", HEALTH, "GUARDIAN_FOR_MINOR", GUARDIAN));
    }

    @Test
    void aVersionForABlockThatIsNotSentIsIgnored() throws Exception {
        Org org = org();
        String art = course(org, "ART", b -> {
            b.put("ageMin", 3);
            b.put("ageMax", 90);
        });
        Login parent = plainUser();
        // An adult without health data: nothing is checked for the guardian and health texts, even when they hold rubbish.
        Map<String, Object> adult = adultBody(art, "Mavi", "Uc");
        consents(adult).put("healthConsentVersion", "not-current");
        consents(adult).put("guardianVersion", "not-current");
        String id = applicationId(submit(parent, adult));
        assertThat(versionsOf(id)).containsOnlyKeys("PRIVACY_NOTICE").containsEntry("PRIVACY_NOTICE", PRIVACY);

        // A child without health data: the guardian version counts, the health one does not.
        Map<String, Object> child = childBody(art, "Nehir", "Dort");
        consents(child).put("healthConsentVersion", "not-current");
        String childId = applicationId(submit(parent, child));
        assertThat(versionsOf(childId)).containsOnlyKeys("PRIVACY_NOTICE", "GUARDIAN_FOR_MINOR").containsEntry("GUARDIAN_FOR_MINOR", GUARDIAN);
    }

    // ---------------------------------------------------------------- withdrawing the health data consent

    @Test
    void withdrawingTheHealthConsentDeletesTheHealthDataAndKeepsTheApplication() throws Exception {
        Org org = org();
        String sports = course(org, "SPORTS", null);
        Login parent = plainUser();
        String support = "Needs the front row " + newTag();
        String id = applicationId(submit(parent, sportsChildBody(sports, "Oya", "Bes", true, support)));
        assertThat(read(getAs(org.owner(), providerBase(org) + id), "$.health.supportNeedsText")).isEqualTo(support);
        act(org.owner(), org, id, "accept");

        String url = accountBase(parent) + id + "/health-consent";
        mvc.perform(authed(delete(url), parent.token())).andExpect(st().isNoContent());

        // The consent row is withdrawn (kept as proof), the health row is gone, the application stays.
        assertThat(jdbc.queryForObject("select count(*) from consent_record where application_id = ?::uuid and consent_type = 'HEALTH_DATA' and withdrawn_at is not null",
                Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from consent_record where application_id = ?::uuid and withdrawn_at is null", Integer.class, id))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from application_health where application_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from application where id = ?::uuid", Integer.class, id)).isEqualTo(1);

        // Both sides see no health data any more; the status is untouched.
        String provider = getAs(org.owner(), providerBase(org) + id);
        assertThat(provider).contains("\"health\":null").doesNotContain(support);
        assertThat(read(provider, "$.status")).isEqualTo("ACCEPTED");
        assertThat(applicantGet(parent, id)).contains("\"health\":null").doesNotContain(support);

        // The activity log has the action and no health value; the provider's managers got a short note without health detail.
        String logged = jdbc.queryForObject("select coalesce(details::text, '') || action from activity_log where target_id = ?::uuid and action = 'APPLICATION_HEALTH_CONSENT_WITHDRAWN'",
                String.class, id);
        assertThat(logged).doesNotContain(support).doesNotContain("35.5").doesNotContain("140");
        List<String> notes = jdbc.queryForList("select payload::text from notification where payload->>'applicationId' = ? and payload->>'status' = 'HEALTH_CONSENT_WITHDRAWN'",
                String.class, id);
        assertThat(notes).hasSize(2);
        assertThat(String.join("", notes)).doesNotContain(support).doesNotContain("health\"");

        // The data export still works and shows the withdrawal.
        String export = getAs(parent, "/api/v1/accounts/" + parent.accountId() + "/data-export");
        assertThat(export).doesNotContain(support);
        List<Object> withdrawnAt = com.jayway.jsonpath.JsonPath.read(export, "$.consents[?(@.type=='HEALTH_DATA')].withdrawnAt");
        assertThat(withdrawnAt).hasSize(1).doesNotContainNull();

        // Second call: nothing active any more.
        MvcResult again = mvc.perform(authed(delete(url), parent.token())).andReturn();
        assertThat(again.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(again.getResponse().getContentAsString(), "$.code")).isEqualTo("HEALTH_CONSENT_NOT_FOUND");
    }

    @Test
    void withdrawingNeedsAnApplicationOfYourOwnWithHealthConsent() throws Exception {
        Org org = org();
        String sports = course(org, "SPORTS", null);
        Login parent = plainUser();
        Login stranger = plainUser();
        String id = applicationId(submit(parent, sportsChildBody(sports, "Pelin", "Alti", false, null)));
        String withoutHealth = applicationId(submit(parent, childBody(sports, "Rana", "Yedi")));

        // Someone else's application under your own account: 404 like an unknown one, nothing deleted.
        MvcResult foreign = mvc.perform(authed(delete(accountBase(stranger) + id + "/health-consent"), stranger.token())).andReturn();
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(foreign.getResponse().getContentAsString(), "$.code")).isEqualTo("APPLICATION_NOT_FOUND");
        MvcResult unknown = mvc.perform(authed(delete(accountBase(stranger) + random() + "/health-consent"), stranger.token())).andReturn();
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        // Someone else's account id: 403, even for an admin.
        MvcResult other = mvc.perform(authed(delete(accountBase(parent) + id + "/health-consent"), stranger.token())).andReturn();
        assertThat(other.getResponse().getStatus()).isEqualTo(403);
        MvcResult adminCall = mvc.perform(authed(delete(accountBase(parent) + id + "/health-consent"), admin().token())).andReturn();
        assertThat(adminCall.getResponse().getStatus()).isEqualTo(403);
        mvc.perform(delete(accountBase(parent) + id + "/health-consent")).andExpect(st().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from application_health where application_id = ?::uuid", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from consent_record where application_id = ?::uuid and withdrawn_at is not null", Integer.class, id)).isZero();

        // An application that never had health data.
        MvcResult none = mvc.perform(authed(delete(accountBase(parent) + withoutHealth + "/health-consent"), parent.token())).andReturn();
        assertThat(none.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(none.getResponse().getContentAsString(), "$.code")).isEqualTo("HEALTH_CONSENT_NOT_FOUND");
    }

    // ---------------------------------------------------------------- helpers

    /** {@code status()} of MockMvcResultMatchers; the base class has an unrelated {@code status(String)}. */
    private static org.springframework.test.web.servlet.result.StatusResultMatchers st() {
        return org.springframework.test.web.servlet.result.MockMvcResultMatchers.status();
    }

    private String getAs(Login who, String url) throws Exception {
        MvcResult r = mvc.perform(authed(get(url), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    /** Submits, expects a 400 with the code, returns the message. */
    private String refusedWith(Login who, Map<String, Object> body, String code) throws Exception {
        MvcResult r = submitRaw(who, body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo(code);
        return read(r.getResponse().getContentAsString(), "$.message");
    }

    private Map<String, String> versionsOf(String applicationId) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        jdbc.query("select consent_type, text_version from consent_record where application_id = ?::uuid",
                rs -> {
                    out.put(rs.getString("consent_type"), rs.getString("text_version"));
                }, applicationId);
        return out;
    }
}
