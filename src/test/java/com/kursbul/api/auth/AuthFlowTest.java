package com.kursbul.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.support.AuthTestBase;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

class AuthFlowTest extends AuthTestBase {

    @Test
    void fullLifecycle_register_verify_login_refreshRotation_reuseDetection_logout_revokeAll() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD);
        String code = mail.lastCode(email, OneTimeCodePurpose.VERIFY_EMAIL).orElseThrow();
        assertThat(code).matches("\\d{6}");

        // Unverified accounts can log in ...
        String body = login(email, PASSWORD).getResponse().getContentAsString();
        String accountId = read(body, "$.accountId");
        String access = read(body, "$.accessToken");
        assertThat(read(body, "$.emailVerified")).isEqualTo("false");
        assertThat(read(body, "$.accessTokenExpiresIn")).isEqualTo("900");

        // ... can read their own account, but verified-only endpoints say EMAIL_NOT_VERIFIED.
        mvc.perform(authed(getReq("/api/v1/accounts/" + accountId), access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.hasPassword").value(true));
        mvc.perform(authed(postJson("/api/v1/accounts/" + accountId + "/sessions/revoke-all", "{}"), access))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        // Wrong code, then the right one.
        mvc.perform(authed(postJson("/api/v1/accounts/" + accountId + "/email-verification/confirm",
                        json("code", "000000".equals(code) ? "111111" : "000000")), access))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OR_EXPIRED_CODE"));
        mvc.perform(authed(postJson("/api/v1/accounts/" + accountId + "/email-verification/confirm", json("code", code)), access))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select email_verified_at is not null from account where id = ?::uuid", Boolean.class, accountId)).isTrue();

        body = login(email, PASSWORD).getResponse().getContentAsString();
        access = read(body, "$.accessToken");
        String refresh1 = read(body, "$.refreshToken");
        assertThat(read(body, "$.emailVerified")).isEqualTo("true");

        // Refresh rotation. A stale Authorization header on the public refresh endpoint is ignored.
        MvcResult r2 = mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", refresh1, "deviceLabel", "  My phone "))
                        .header("Authorization", "Bearer expired.or.garbage"))
                .andExpect(status().isOk()).andReturn();
        String refresh2 = read(r2.getResponse().getContentAsString(), "$.refreshToken");
        assertThat(refresh2).isNotEqualTo(refresh1);
        assertThat(jdbc.queryForObject("select device_label from refresh_token where used_at is null and account_id = ?::uuid order by created_at desc limit 1",
                String.class, accountId)).isEqualTo("My phone");
        // Only hashes are stored.
        assertThat(jdbc.queryForObject("select count(*) from refresh_token where token_hash in (?, ?)", Integer.class, refresh1, refresh2)).isZero();

        // Reuse of the old token: 401, and the whole family (including refresh2) is revoked.
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", refresh1)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", refresh2)))
                .andExpect(status().isUnauthorized());

        // Logout revokes the family of the given token.
        MvcResult r3 = login(email, PASSWORD);
        String access3 = read(r3.getResponse().getContentAsString(), "$.accessToken");
        String refresh3 = read(r3.getResponse().getContentAsString(), "$.refreshToken");
        mvc.perform(authed(postJson("/api/v1/auth/logout", json("refreshToken", refresh3)), access3)).andExpect(status().isNoContent());
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", refresh3))).andExpect(status().isUnauthorized());

        // "Log out everywhere": the access token stops working at once (token version).
        MvcResult r4 = login(email, PASSWORD);
        String access4 = read(r4.getResponse().getContentAsString(), "$.accessToken");
        String refresh4 = read(r4.getResponse().getContentAsString(), "$.refreshToken");
        mvc.perform(authed(getReq("/api/v1/accounts/" + accountId), access4)).andExpect(status().isOk());
        mvc.perform(authed(postJson("/api/v1/accounts/" + accountId + "/sessions/revoke-all", "{}"), access4)).andExpect(status().isNoContent());
        mvc.perform(authed(getReq("/api/v1/accounts/" + accountId), access4))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", refresh4))).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameAnswer() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD);
        MvcResult wrong = login(email, "WrongPassword123");
        MvcResult unknown = login(uniqueEmail(), "WrongPassword123");
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401).isEqualTo(unknown.getResponse().getStatus());
        assertThat(wrong.getResponse().getContentAsString()).isEqualTo(unknown.getResponse().getContentAsString());
        assertThat(read(wrong.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void signUpRejectsRoleAndExtraFieldsAndAdminType() throws Exception {
        String base = registerBody(uniqueEmail(), PASSWORD);
        mvc.perform(postJson("/api/v1/auth/register", base.replace("}", ",\"role\":\"ADMIN\"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(postJson("/api/v1/auth/register", base.replace("\"accountType\":\"USER\"", "\"accountType\":\"ADMIN\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/api/v1/auth/register", base.replace("}", ",\"emailVerifiedAt\":\"2020-01-01T00:00:00Z\"}")))
                .andExpect(status().isBadRequest());
        // PROVIDER_MANAGER is allowed.
        mvc.perform(postJson("/api/v1/auth/register", registerBody(uniqueEmail(), PASSWORD).replace("\"USER\"", "\"PROVIDER_MANAGER\"")))
                .andExpect(status().isAccepted());
    }

    @Test
    void signUpRejectsUnder18AndWeakPasswordsAndBadEmail() throws Exception {
        String underage = registerBody(uniqueEmail(), PASSWORD).replace("1990-05-17", java.time.LocalDate.now().minusYears(17).toString());
        mvc.perform(postJson("/api/v1/auth/register", underage))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNDERAGE"));
        for (String weak : new String[] {"short1", "onlyletterslong", "1234567890123"}) {
            mvc.perform(postJson("/api/v1/auth/register", registerBody(uniqueEmail(), weak)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        }
        mvc.perform(postJson("/api/v1/auth/register", registerBody(uniqueEmail(), "a1".repeat(70))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(postJson("/api/v1/auth/register", registerBody("not-an-email", PASSWORD)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(postJson("/api/v1/auth/register", registerBody("user@localhost", PASSWORD)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void signUpRejectsBlankOrMeaninglessNamesAndImpossibleDates() throws Exception {
        String[] badNames = {"", "   ", "\u00A0\u00A0", "123", "-Ali", ".", "Ali3", "<b>Ali</b>", "Ali\u200B", "Ali!"};
        for (String bad : badNames) {
            String body = json("email", uniqueEmail(), "password", PASSWORD, "firstName", bad, "lastName", "Person",
                    "birthDate", "1990-05-17", "accountType", "USER", "acceptedTermsVersion", "2026-12-01", "acceptedPrivacyVersion", "2026-12-01");
            mvc.perform(postJson("/api/v1/auth/register", body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (String date : new String[] {"1990-02-30", "17.05.1990", "1899-12-31", java.time.LocalDate.now().plusDays(1).toString()}) {
            mvc.perform(postJson("/api/v1/auth/register", registerBody(uniqueEmail(), PASSWORD).replace("1990-05-17", date)))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void signUpAcceptsRealNamesAndTidiesSpaces() throws Exception {
        String email = uniqueEmail();
        String body = json("email", email, "password", PASSWORD, "firstName", "  Ayşe   Nur ", "lastName", "O\u2019Brien-Çelik",
                "birthDate", "1990-05-17", "accountType", "USER", "acceptedTermsVersion", "2026-12-01", "acceptedPrivacyVersion", "2026-12-01");
        mvc.perform(postJson("/api/v1/auth/register", body)).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("select first_name || '|' || last_name from account where email = ?::citext", String.class, email))
                .isEqualTo("Ayşe Nur|O\u2019Brien-Çelik");
    }

    @Test
    void signUpStoresConsentsAndNormalisesEmail() throws Exception {
        String email = uniqueEmail();
        mvc.perform(postJson("/api/v1/auth/register", registerBody("  " + email.toUpperCase() + " ", PASSWORD)))
                .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("select count(*) from consent_record c join account a on a.id = c.account_id "
                + "where a.email = ?::citext and c.consent_type in ('TERMS','PRIVACY_NOTICE')", Integer.class, email)).isEqualTo(2);
        assertThat(mail.lastCode(email, OneTimeCodePurpose.VERIFY_EMAIL)).isPresent();
        // Only a hash of the password is stored (Argon2id).
        assertThat(jdbc.queryForObject("select password_hash from auth_identity where subject = ?", String.class, email)).startsWith("$argon2id$");
    }

    @Test
    void duplicateSignUpLooksTheSameAndDoesNotChangeTheAccount() throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD);
        long mails = mail.count(email, OneTimeCodePurpose.VERIFY_EMAIL);
        MvcResult second = mvc.perform(postJson("/api/v1/auth/register", registerBody(email, "Another1Password"))).andReturn();
        assertThat(second.getResponse().getStatus()).isEqualTo(202);
        assertThat(mail.count(email, OneTimeCodePurpose.VERIFY_EMAIL)).isEqualTo(mails);
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(200);
        assertThat(login(email, "Another1Password").getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void anotherAccountsIdIsForbiddenAndNoTokenIsUnauthorized() throws Exception {
        String a = registerVerifyAndLogin(uniqueEmail());
        String b = registerVerifyAndLogin(uniqueEmail());
        String idA = read(a, "$.accountId");
        String idB = read(b, "$.accountId");
        mvc.perform(authed(getReq("/api/v1/accounts/" + idB), read(a, "$.accessToken")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + idB, json("password", PASSWORD)), read(a, "$.accessToken")))
                .andExpect(status().isForbidden());
        // An id that does not exist looks the same as another person's id.
        mvc.perform(authed(getReq("/api/v1/accounts/" + UUID.randomUUID()), read(a, "$.accessToken"))).andExpect(status().isForbidden());
        mvc.perform(getReq("/api/v1/accounts/" + idA)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(getReq("/api/v1/unknown-endpoint")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminCanReadAnyAccount() throws Exception {
        String user = registerVerifyAndLogin(uniqueEmail());
        String adminEmail = uniqueEmail();
        String admin = registerVerifyAndLogin(adminEmail);
        jdbc.update("update account set account_type = 'ADMIN' where email = ?::citext", adminEmail);
        mvc.perform(authed(getReq("/api/v1/accounts/" + read(user, "$.accountId")), read(admin, "$.accessToken")))
                .andExpect(status().isOk());
    }

    @Test
    void tokensWithBadSignatureOrNoSignatureAreRejected() throws Exception {
        String body = registerVerifyAndLogin(uniqueEmail());
        String id = read(body, "$.accountId");
        String access = read(body, "$.accessToken");
        String[] parts = access.split("\\.");
        // Tampered payload with the old signature.
        String payload = new String(Base64.getUrlDecoder().decode(parts[1])).replace(id, UUID.randomUUID().toString());
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes()) + "." + parts[2];
        mvc.perform(authed(getReq("/api/v1/accounts/" + id), tampered)).andExpect(status().isUnauthorized());
        // alg none.
        String none = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes()) + "." + parts[1] + ".";
        mvc.perform(authed(getReq("/api/v1/accounts/" + id), none)).andExpect(status().isUnauthorized());
    }

    @Test
    void disabledAccountCannotLoginAndOldTokensStopWorking() throws Exception {
        String email = uniqueEmail();
        String body = registerVerifyAndLogin(email);
        jdbc.update("update account set status = 'DISABLED' where email = ?::citext", email);
        mvc.perform(authed(getReq("/api/v1/accounts/" + read(body, "$.accountId")), read(body, "$.accessToken")))
                .andExpect(status().isUnauthorized());
        MvcResult r = login(email, PASSWORD);
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("ACCOUNT_DISABLED");
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", read(body, "$.refreshToken"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredRefreshTokenIsRejected() throws Exception {
        String body = registerVerifyAndLogin(uniqueEmail());
        jdbc.update("update refresh_token set expires_at = now() - interval '1 minute' where account_id = ?::uuid", read(body, "$.accountId"));
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", read(body, "$.refreshToken"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordResetFlowRevokesAllSessions() throws Exception {
        String email = uniqueEmail();
        String body = registerVerifyAndLogin(email);
        String access = read(body, "$.accessToken");
        String refresh = read(body, "$.refreshToken");
        String id = read(body, "$.accountId");

        // Same 202 answer for an unknown email, and no mail is sent for it.
        MvcResult known = mvc.perform(postJson("/api/v1/auth/password-reset/request", json("email", email))).andExpect(status().isAccepted()).andReturn();
        String unknownEmail = uniqueEmail();
        MvcResult unknown = mvc.perform(postJson("/api/v1/auth/password-reset/request", json("email", unknownEmail))).andExpect(status().isAccepted()).andReturn();
        assertThat(known.getResponse().getContentAsString()).isEqualTo(unknown.getResponse().getContentAsString());
        assertThat(mail.count(unknownEmail, OneTimeCodePurpose.RESET_PASSWORD)).isZero();

        String code = mail.lastCode(email, OneTimeCodePurpose.RESET_PASSWORD).orElseThrow();
        // A weak new password does not use up the code.
        mvc.perform(postJson("/api/v1/auth/password-reset/confirm", json("email", email, "code", code, "newPassword", "short")))
                .andExpect(status().isBadRequest());
        String newPassword = "BrandNew4Password";
        mvc.perform(postJson("/api/v1/auth/password-reset/confirm", json("email", email, "code", code, "newPassword", newPassword)))
                .andExpect(status().isNoContent());
        // The code works once only.
        mvc.perform(postJson("/api/v1/auth/password-reset/confirm", json("email", email, "code", code, "newPassword", "Another9Password")))
                .andExpect(status().isBadRequest());

        mvc.perform(authed(getReq("/api/v1/accounts/" + id), access)).andExpect(status().isUnauthorized());
        mvc.perform(postJson("/api/v1/auth/refresh", json("refreshToken", refresh))).andExpect(status().isUnauthorized());
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(401);
        assertThat(login(email, newPassword).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void codeIsDeadAfterFiveWrongTries() throws Exception {
        String email = uniqueEmail();
        registerVerifyAndLogin(email);
        mvc.perform(postJson("/api/v1/auth/password-reset/request", json("email", email))).andExpect(status().isAccepted());
        String code = mail.lastCode(email, OneTimeCodePurpose.RESET_PASSWORD).orElseThrow();
        String wrong = "000000".equals(code) ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            mvc.perform(postJson("/api/v1/auth/password-reset/confirm", json("email", email, "code", wrong, "newPassword", "BrandNew4Password")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OR_EXPIRED_CODE"));
        }
        // Even the right code is refused now.
        mvc.perform(postJson("/api/v1/auth/password-reset/confirm", json("email", email, "code", code, "newPassword", "BrandNew4Password")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OR_EXPIRED_CODE"));
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void resendHasACooldownAndANewCodeKillsTheOldOne() throws Exception {
        String email = uniqueEmail();
        String body = registerAndLogin(email);
        String id = read(body, "$.accountId");
        String access = read(body, "$.accessToken");
        String oldCode = mail.lastCode(email, OneTimeCodePurpose.VERIFY_EMAIL).orElseThrow();
        mvc.perform(authed(postJson("/api/v1/accounts/" + id + "/email-verification/resend", "{}"), access))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("CODE_COOLDOWN"))
                .andExpect(header().exists("Retry-After"));
        jdbc.update("update one_time_code set created_at = now() - interval '2 minutes' where account_id = ?::uuid", id);
        mvc.perform(authed(postJson("/api/v1/accounts/" + id + "/email-verification/resend", "{}"), access)).andExpect(status().isAccepted());
        String newCode = mail.lastCode(email, OneTimeCodePurpose.VERIFY_EMAIL).orElseThrow();
        if (!newCode.equals(oldCode)) {
            mvc.perform(authed(postJson("/api/v1/accounts/" + id + "/email-verification/confirm", json("code", oldCode)), access))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(authed(postJson("/api/v1/accounts/" + id + "/email-verification/confirm", json("code", newCode)), access))
                .andExpect(status().isNoContent());
    }

    @Test
    void changePasswordChecksCurrentPasswordAndEndsAllSessions() throws Exception {
        String email = uniqueEmail();
        String body = registerVerifyAndLogin(email);
        String id = read(body, "$.accountId");
        String access = read(body, "$.accessToken");
        mvc.perform(authed(putJson("/api/v1/accounts/" + id + "/password",
                        json("currentPassword", "WrongPassword123", "newPassword", "BrandNew4Password")), access))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REAUTHENTICATION_FAILED"));
        mvc.perform(authed(putJson("/api/v1/accounts/" + id + "/password",
                        json("currentPassword", PASSWORD, "newPassword", "BrandNew4Password")), access))
                .andExpect(status().isNoContent());
        mvc.perform(authed(getReq("/api/v1/accounts/" + id), access)).andExpect(status().isUnauthorized());
        assertThat(login(email, "BrandNew4Password").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void robotsTxtIsPublicAndEveryAnswerIsNoindex() throws Exception {
        mvc.perform(getReq("/robots.txt"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("Allow: /api/v1/courses/*/public")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Robots-Tag", "noindex, nofollow"));
        mvc.perform(getReq("/actuator/info"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Robots-Tag", "noindex, nofollow"));
    }

    @Test
    void healthIsPublicButOtherActuatorPathsAreNot() throws Exception {
        mvc.perform(getReq("/actuator/health")).andExpect(status().isOk());
        mvc.perform(getReq("/actuator/info")).andExpect(status().isUnauthorized());
    }

    @Test
    void jsonOnly_andErrorBodiesNeverEchoInput() throws Exception {
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                        .contentType("text/plain").content("email=a"))
                .andExpect(status().isUnsupportedMediaType()).andReturn();
        assertThat(r.getResponse().getContentAsString()).contains("UNSUPPORTED_MEDIA_TYPE");
        String secret = "MyVerySecret123";
        MvcResult bad = mvc.perform(postJson("/api/v1/auth/login", json("email", "nope", "password", secret)))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(bad.getResponse().getContentAsString()).doesNotContain(secret).doesNotContain("nope");
    }
}
