package com.kursbul.api.auth.social;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.client.GoogleTokenVerifier;
import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.support.SocialTestBase;
import com.kursbul.api.support.SocialTokens;
import com.kursbul.api.util.FieldEncryptor;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

class SocialSignInTest extends SocialTestBase {

    @Autowired
    FieldEncryptor encryptor;

    // ---- Google ----

    @Test
    void newGoogleUserSignsUpThenSignsInAgain() throws Exception {
        String sub = sub();
        String email = uniqueEmail();
        MvcResult first = google(SocialTokens.google(sub, email).sign());
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        String body = first.getResponse().getContentAsString();
        assertThat(read(body, "$.result")).isEqualTo("SIGNUP_REQUIRED");
        assertThat(read(body, "$.email")).isEqualTo(email);
        assertThat(read(body, "$.firstName")).isEqualTo("Gül");
        assertThat(body).doesNotContain("accessToken");
        // Nothing is created before the form is completed.
        assertThat(jdbc.queryForObject("select count(*) from account where email = ?::citext", Integer.class, email)).isZero();

        String session = complete(read(body, "$.signupToken"));
        String accountId = read(session, "$.accountId");
        assertThat(read(session, "$.emailVerified")).isEqualTo("true");
        assertThat(jdbc.queryForObject("select email_verified_at is not null from account where id = ?::uuid", Boolean.class, accountId)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from consent_record where account_id = ?::uuid", Integer.class, accountId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select account_type from account where id = ?::uuid", String.class, accountId)).isEqualTo("USER");
        mvc.perform(authed(getReq("/api/v1/accounts/" + accountId), read(session, "$.accessToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasPassword").value(false));

        MvcResult second = google(SocialTokens.google(sub, email).sign());
        String secondBody = second.getResponse().getContentAsString();
        assertThat(read(secondBody, "$.result")).isEqualTo("SESSION");
        assertThat(read(secondBody, "$.accountId")).isEqualTo(accountId);
        assertThat(jdbc.queryForObject("select last_used_at is not null from auth_identity where account_id = ?::uuid", Boolean.class, accountId)).isTrue();
    }

    @Test
    void googleTokenProblemsAreAllTheSame401() throws Exception {
        String email = uniqueEmail();
        assertInvalid(SocialTokens.google(sub(), email).aud("some-other-client").sign());
        assertInvalid(SocialTokens.google(sub(), email).iss("https://evil.example").sign());
        assertInvalid(SocialTokens.google(sub(), email).iat(Instant.now().minusSeconds(7200)).exp(Instant.now().minusSeconds(3600)).sign());
        assertInvalid(SocialTokens.google(sub(), email).claim("email_verified", false).sign());
        assertInvalid(SocialTokens.google(sub(), email).without("email").sign());
        assertInvalid(SocialTokens.google(sub(), email).sign(SocialTokens.OTHER_KEYS));
        assertInvalid("not.a.jwt");
        String valid = SocialTokens.google(sub(), email).sign();
        assertInvalid(valid.substring(0, valid.length() - 4) + "AAAA");
        // both accepted issuer spellings and a second configured client id work
        assertThat(google(SocialTokens.google(sub(), uniqueEmail()).iss("accounts.google.com").aud("other-google-client").sign()).getResponse().getStatus()).isEqualTo(200);
        assertThat(accountsWith(email)).isZero();
    }

    private void assertInvalid(String token) throws Exception {
        MvcResult r = google(token);
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_SOCIAL_TOKEN");
    }

    // ---- Apple ----

    @Test
    void appleNonceMustMatch() throws Exception {
        String sub = sub();
        MvcResult wrong = apple(SocialTokens.apple(sub, uniqueEmail(), "raw-nonce-1").sign(), "raw-nonce-2");
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(wrong.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_SOCIAL_TOKEN");
        // The raw value in the claim (instead of its hash) is wrong too.
        assertThat(apple(SocialTokens.apple(sub, uniqueEmail(), "x").claim("nonce", "raw-nonce-1").sign(), "raw-nonce-1").getResponse().getStatus()).isEqualTo(401);
        // No nonce claim at all.
        assertThat(apple(SocialTokens.apple(sub, uniqueEmail(), "x").without("nonce").sign(), "x").getResponse().getStatus()).isEqualTo(401);
        MvcResult ok = apple(SocialTokens.apple(sub, uniqueEmail(), "raw-nonce-1").sign(), "raw-nonce-1");
        assertThat(read(ok.getResponse().getContentAsString(), "$.result")).isEqualTo("SIGNUP_REQUIRED");
    }

    @Test
    void appleNameThatBreaksTheNameRuleIsDroppedNotRefused() throws Exception {
        MvcResult res = apple(SocialTokens.apple(sub(), uniqueEmail(), "n1").sign(), "n1", "firstName", "123", "lastName", "  Demir  ");
        String body = res.getResponse().getContentAsString();
        assertThat(read(body, "$.result")).isEqualTo("SIGNUP_REQUIRED");
        assertThat(body).doesNotContain("\"firstName\":\"123\"");
        assertThat(read(body, "$.lastName")).isEqualTo("Demir");
    }

    @Test
    void appleSignInWithoutEmailWorksOnceTheIdentityExists() throws Exception {
        String sub = sub();
        String email = uniqueEmail();
        // First sign-in: Apple gives the name to the app, which passes it on, and the token has the email.
        MvcResult first = apple(SocialTokens.apple(sub, email, "n1").sign(), "n1", "firstName", "Ayşe", "lastName", "Demir");
        String body = first.getResponse().getContentAsString();
        assertThat(read(body, "$.firstName")).isEqualTo("Ayşe");
        assertThat(read(body, "$.lastName")).isEqualTo("Demir");
        String accountId = read(complete(read(body, "$.signupToken")), "$.accountId");

        MvcResult later = apple(SocialTokens.apple(sub, null, "n2").sign(), "n2");
        assertThat(read(later.getResponse().getContentAsString(), "$.result")).isEqualTo("SESSION");
        assertThat(read(later.getResponse().getContentAsString(), "$.accountId")).isEqualTo(accountId);
    }

    @Test
    void newAppleUserWithoutAnEmailCannotSignUp() throws Exception {
        MvcResult r = apple(SocialTokens.apple(sub(), null, "n1").sign(), "n1");
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("SOCIAL_EMAIL_MISSING");
    }

    // ---- linking by email ----

    @Test
    void verifiedPasswordAccountIsLinkedAutomatically() throws Exception {
        String email = uniqueEmail();
        String accountId = read(registerVerifyAndLogin(email), "$.accountId");
        String sub = sub();
        MvcResult r = google(SocialTokens.google(sub, email).sign());
        String body = r.getResponse().getContentAsString();
        assertThat(read(body, "$.result")).isEqualTo("SESSION");
        assertThat(read(body, "$.accountId")).isEqualTo(accountId);
        assertThat(jdbc.queryForObject("select count(*) from auth_identity where account_id = ?::uuid", Integer.class, accountId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from auth_identity where account_id = ?::uuid and method = 'GOOGLE' and subject = ?",
                Integer.class, accountId, sub)).isEqualTo(1);
    }

    @Test
    void unverifiedAccountIsNotLinked() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD);
        MvcResult r = google(SocialTokens.google(sub(), email).sign());
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("ACCOUNT_EXISTS_UNVERIFIED");
        assertThat(jdbc.queryForObject("select count(*) from auth_identity ai join account a on a.id = ai.account_id where a.email = ?::citext and ai.method = 'GOOGLE'",
                Integer.class, email)).isZero();
    }

    // ---- signup token vs access token ----

    @Test
    void signupTokenAndAccessTokenCannotBeSwapped() throws Exception {
        MvcResult r = google(SocialTokens.google(sub(), uniqueEmail()).sign());
        String signup = read(r.getResponse().getContentAsString(), "$.signupToken");
        // A signup token is not an access token ...
        mvc.perform(authed(getReq("/api/v1/accounts/" + java.util.UUID.randomUUID()), signup)).andExpect(status().isUnauthorized());
        // ... and an access token is not a signup token.
        String session = registerVerifyAndLogin(uniqueEmail());
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(read(session, "$.accessToken"), "1990-05-17")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SIGNUP_TOKEN"));
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody("garbage", "1990-05-17"))).andExpect(status().isUnauthorized());
    }

    @Test
    void completeRejectsUnderageAndReuse() throws Exception {
        String email = uniqueEmail();
        String signup = read(google(SocialTokens.google(sub(), email).sign()).getResponse().getContentAsString(), "$.signupToken");
        String young = java.time.LocalDate.now().minusYears(17).toString();
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(signup, young)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNDERAGE"));
        assertThat(accountsWith(email)).isZero();
        // No role field.
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(signup, "1990-05-17").replace("\"USER\"", "\"ADMIN\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(signup, "1990-05-17").replace("}", ",\"role\":\"ADMIN\"}")))
                .andExpect(status().isBadRequest());

        complete(signup);
        // The same token again: the identity exists now.
        mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(signup, "1990-05-17")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDENTITY_IN_USE"));
    }

    // ---- Apple code exchange ----

    @Test
    void appleRefreshTokenIsStoredEncrypted() throws Exception {
        appleClient.refreshTokenByCode.put("code-1", "apple-refresh-secret-1");
        String sub = sub();
        String session = appleSignUp(sub, uniqueEmail(), "n1", "code-1");
        String stored = jdbc.queryForObject("select provider_refresh_token_enc from auth_identity where method = 'APPLE' and subject = ?", String.class, sub);
        assertThat(stored).startsWith("v1:").doesNotContain("apple-refresh-secret-1");
        assertThat(encryptor.decrypt(stored)).contains("apple-refresh-secret-1").startsWith(SocialTokens.APPLE_CLIENT);
        assertThat(session).isNotBlank();
    }

    @Test
    void failedAppleExchangeDoesNotBlockSignIn() throws Exception {
        appleClient.failExchange = true;
        String sub = sub();
        String session = appleSignUp(sub, uniqueEmail(), "n1", "code-x");
        assertThat(read(session, "$.result")).isEqualTo("SESSION");
        assertThat(jdbc.queryForObject("select provider_refresh_token_enc from auth_identity where method = 'APPLE' and subject = ?", String.class, sub)).isNull();
    }

    // ---- not configured ----

    @Test
    void providerWithoutClientIdsAnswers503() {
        SocialProperties none = new SocialProperties(java.util.List.of(), java.util.List.of(), null, null, null, null, null, null);
        var decoders = new com.kursbul.api.client.SocialJwtDecoders(null, null);
        GoogleTokenVerifier google = new GoogleTokenVerifier(decoders, none, java.time.Clock.systemUTC());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> google.verify("x", null))
                .isInstanceOfSatisfying(com.kursbul.api.exception.ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(503);
                    assertThat(e.getCode()).isEqualTo("PROVIDER_NOT_CONFIGURED");
                });
    }

    private int accountsWith(String email) {
        return jdbc.queryForObject("select count(*) from account where email = ?::citext", Integer.class, email);
    }

}
