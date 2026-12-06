package com.kursbul.api.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.support.SocialTestBase;
import com.kursbul.api.support.SocialTokens;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** The public versions endpoint, and that sign-up (email and social) and "accept again" take only the current versions (docs/26). Default settings: every version is 2026-12-01. */
class LegalVersionsTest extends SocialTestBase {

    private static final String CURRENT = "2026-12-01";

    @Test
    void versionsArePublicWithTheConfiguredValuesAndAnHourOfCache() throws Exception {
        mvc.perform(getReq("/api/v1/legal/versions"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=3600, public"))
                .andExpect(jsonPath("$.terms.version").value(CURRENT))
                .andExpect(jsonPath("$.terms.urlTr").value("https://kursbul.app/yasal/kullanim-kosullari"))
                .andExpect(jsonPath("$.terms.urlEn").value("https://kursbul.app/en/legal/terms-of-use"))
                .andExpect(jsonPath("$.privacy.version").value(CURRENT))
                .andExpect(jsonPath("$.privacy.urlTr").value("https://kursbul.app/yasal/aydinlatma-metni"))
                .andExpect(jsonPath("$.privacy.urlEn").value("https://kursbul.app/en/legal/privacy-notice"))
                .andExpect(jsonPath("$.healthConsent.version").value(CURRENT))
                .andExpect(jsonPath("$.healthConsent.urlTr").value("https://kursbul.app/yasal/acik-riza"))
                .andExpect(jsonPath("$.healthConsent.urlEn").value("https://kursbul.app/en/legal/health-data-consent"))
                .andExpect(jsonPath("$.guardian.version").value(CURRENT))
                .andExpect(jsonPath("$.guardian.urlTr").value("https://kursbul.app/yasal/veli-beyani"))
                .andExpect(jsonPath("$.guardian.urlEn").value("https://kursbul.app/en/legal/guardian-declaration"))
                .andExpect(jsonPath("$.cookies.version").value(CURRENT))
                .andExpect(jsonPath("$.cookies.urlTr").value("https://kursbul.app/yasal/cerez-politikasi"))
                .andExpect(jsonPath("$.cookies.urlEn").value("https://kursbul.app/en/legal/cookie-policy"));
        // A stale or garbage token on a public route is ignored, not a 401.
        mvc.perform(authed(getReq("/api/v1/legal/versions"), "not-a-token")).andExpect(status().isOk());
    }

    @Test
    void emailSignUpWithAnOldVersionIs400AndCreatesNothing() throws Exception {
        String email = uniqueEmail();
        for (String[] versions : new String[][] {{"2026-11-30", CURRENT, "terms of use"}, {CURRENT, "2026-11-30", "privacy notice"}}) {
            String body = json("email", email, "password", PASSWORD, "firstName", "Test", "lastName", "Person", "birthDate", "1990-05-17",
                    "accountType", "USER", "acceptedTermsVersion", versions[0], "acceptedPrivacyVersion", versions[1]);
            mvc.perform(postJson("/api/v1/auth/register", body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(versions[2])));
        }
        assertThat(jdbc.queryForObject("select count(*) from account where email = ?", Integer.class, email)).isZero();
        register(email, PASSWORD);
        assertThat(jdbc.queryForObject("select count(*) from account where email = ?", Integer.class, email)).isEqualTo(1);
    }

    @Test
    void socialSignUpCompletionWithAnOldVersionIs400ThenTheCurrentOneWorks() throws Exception {
        MvcResult r = google(SocialTokens.google(sub(), uniqueEmail()).sign());
        String token = read(r.getResponse().getContentAsString(), "$.signupToken");
        for (String[] versions : new String[][] {{"2026-11-30", CURRENT, "terms of use"}, {CURRENT, "2026-11-30", "privacy notice"}}) {
            String body = json("signupToken", token, "birthDate", "1990-05-17", "accountType", "USER", "acceptedTermsVersion", versions[0],
                    "acceptedPrivacyVersion", versions[1], "firstName", "Ayşe", "lastName", "Demir");
            mvc.perform(postJson("/api/v1/auth/social/complete", body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(versions[2])));
        }
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(token, "1990-05-17"))).andExpect(status().isOk());
    }

    @Test
    void theAccountAnswerShowsTheAcceptedVersionsAndNoUpdateIsNeeded() throws Exception {
        String login = registerVerifyAndLogin(uniqueEmail());
        String id = read(login, "$.accountId");
        String token = read(login, "$.accessToken");
        mvc.perform(authed(getReq("/api/v1/accounts/" + id), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedTermsVersion").value(CURRENT))
                .andExpect(jsonPath("$.acceptedPrivacyVersion").value(CURRENT))
                .andExpect(jsonPath("$.legalUpdateRequired").value(false));
    }

    @Test
    void acceptingAgainNeedsTheCurrentVersionsAndOnlyForYourself() throws Exception {
        String login = registerVerifyAndLogin(uniqueEmail());
        String id = read(login, "$.accountId");
        String token = read(login, "$.accessToken");
        String url = "/api/v1/accounts/" + id + "/consents";
        mvc.perform(authed(postJson(url, json("termsVersion", "2026-11-30", "privacyVersion", CURRENT)), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"));
        mvc.perform(authed(postJson(url, json("termsVersion", CURRENT, "privacyVersion", "2026-11-30")), token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LEGAL_VERSION_OUTDATED"));
        mvc.perform(authed(postJson(url, json("termsVersion", CURRENT)), token)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("select count(*) from consent_record where account_id = ?::uuid", Integer.class, id)).isEqualTo(2);

        mvc.perform(authed(postJson(url, json("termsVersion", CURRENT, "privacyVersion", CURRENT)), token)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from consent_record where account_id = ?::uuid and application_id is null", Integer.class, id)).isEqualTo(4);

        String other = read(registerVerifyAndLogin(uniqueEmail()), "$.accessToken");
        mvc.perform(authed(postJson(url, json("termsVersion", CURRENT, "privacyVersion", CURRENT)), other))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(postJson(url, json("termsVersion", CURRENT, "privacyVersion", CURRENT))).andExpect(status().isUnauthorized());
    }
}
