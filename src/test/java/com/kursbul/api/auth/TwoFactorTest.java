package com.kursbul.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SocialTestBase;
import com.kursbul.api.support.SocialTokens;
import com.kursbul.api.util.auth.Totp;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** Two-factor sign-in of admins (docs 13 and 23, owner decision A4): TOTP vectors, enrolment, the sign-in challenge, reuse, recovery codes, the admin gate. */
class TwoFactorTest extends SocialTestBase {

    /** An admin: signed up with a password, verified, role flipped in the database. Returns {accountId, email, accessToken}. */
    private String[] newAdmin() throws Exception {
        String email = uniqueEmail();
        String body = registerVerifyAndLogin(email);
        String id = read(body, "$.accountId");
        jdbc.update("update account set account_type = 'ADMIN' where id = ?::uuid", id);
        return new String[] {id, email, read(body, "$.accessToken")};
    }

    private String base(String accountId) {
        return "/api/v1/accounts/" + accountId + "/two-factor";
    }

    private MvcResult post(String url, String token, String body) throws Exception {
        var b = postJson(url, body);
        return mvc.perform(token == null ? b : authed(b, token)).andReturn();
    }

    private MvcResult get(String url, String token) throws Exception {
        return mvc.perform(authed(getReq(url), token)).andReturn();
    }

    private static String content(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString();
    }

    /** Enrols; returns {secret, recoveryCodes joined by space}. */
    private String[] enrol(String[] admin) throws Exception {
        MvcResult start = post(base(admin[0]) + "/enrolment", admin[2], "{}");
        assertThat(start.getResponse().getStatus()).as(content(start)).isEqualTo(201);
        String secret = read(content(start), "$.secret");
        MvcResult confirm = post(base(admin[0]) + "/confirm", admin[2], json("code", code(secret, admin[0], false)));
        assertThat(confirm.getResponse().getStatus()).as(content(confirm)).isEqualTo(200);
        List<String> codes = JsonPath.read(content(confirm), "$.recoveryCodes");
        return new String[] {secret, String.join(" ", codes)};
    }

    /** The current code; with {@code reset} the newest used step is forgotten first (a test cannot wait 30 seconds between codes). */
    private String code(String secret, String accountId, boolean reset) {
        if (reset) {
            jdbc.update("update admin_two_factor set last_used_step = 0 where account_id = ?::uuid", accountId);
        }
        return Totp.code(Totp.fromBase32(secret), Totp.stepOf(Instant.now()));
    }

    private String challengeFor(String[] admin) throws Exception {
        MvcResult r = login(admin[1], PASSWORD);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(content(r), "$.result")).isEqualTo("TWO_FACTOR_REQUIRED");
        assertThat(content(r)).doesNotContain("accessToken").doesNotContain("refreshToken");
        return read(content(r), "$.challengeToken");
    }

    private MvcResult verify(String challenge, String code) throws Exception {
        return post("/api/v1/auth/2fa/verify", null, json("challengeToken", challenge, "code", code));
    }

    @Test
    void totpMatchesTheRfc6238TestVectors() {
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        // RFC 6238 appendix B (SHA-1, 8 digits); the 6-digit code is the last six digits of the same number.
        assertThat(Totp.code(secret, 59L / 30)).isEqualTo("287082");
        assertThat(Totp.code(secret, 1111111109L / 30)).isEqualTo("081804");
        assertThat(Totp.code(secret, 1111111111L / 30)).isEqualTo("050471");
        assertThat(Totp.code(secret, 1234567890L / 30)).isEqualTo("005924");
        assertThat(Totp.code(secret, 2000000000L / 30)).isEqualTo("279037");
        assertThat(Totp.code(secret, 20000000000L / 30)).isEqualTo("353130");
        // Base32 round trip, and the RFC 4648 example.
        assertThat(Totp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
        assertThat(Totp.fromBase32("mzxw6ytboi")).isEqualTo("foobar".getBytes(StandardCharsets.US_ASCII));
        // Window: one step either side, never two; and never a step at or below the last used one.
        Instant at = Instant.ofEpochSecond(1111111109L);
        long step = Totp.stepOf(at);
        assertThat(Totp.acceptedStep(secret, Totp.code(secret, step), at, 0)).hasValue(step);
        assertThat(Totp.acceptedStep(secret, Totp.code(secret, step - 1), at, 0)).hasValue(step - 1);
        assertThat(Totp.acceptedStep(secret, Totp.code(secret, step + 1), at, 0)).hasValue(step + 1);
        assertThat(Totp.acceptedStep(secret, Totp.code(secret, step + 2), at, 0)).isEmpty();
        assertThat(Totp.acceptedStep(secret, Totp.code(secret, step), at, step)).isEmpty();
        assertThat(Totp.acceptedStep(secret, "12345", at, 0)).isEmpty();
    }

    @Test
    void enrolmentConfirmAndRecoveryCodesAreStoredSafely() throws Exception {
        String[] admin = newAdmin();
        String status = content(get(base(admin[0]), admin[2]));
        assertThat(read(status, "$.enabled")).isEqualTo("false");

        MvcResult start = post(base(admin[0]) + "/enrolment", admin[2], "{}");
        assertThat(start.getResponse().getStatus()).isEqualTo(201);
        String secret = read(content(start), "$.secret");
        assertThat(read(content(start), "$.otpauthUri")).startsWith("otpauth://totp/Kursbul:").contains("secret=" + secret)
                .contains("algorithm=SHA1").contains("digits=6").contains("period=30");
        // Stored encrypted, never in clear.
        String stored = jdbc.queryForObject("select secret_enc from admin_two_factor where account_id = ?::uuid", String.class, admin[0]);
        assertThat(stored).startsWith("v1:").doesNotContain(secret);
        assertThat(read(content(get(base(admin[0]), admin[2])), "$.enrolmentPending")).isEqualTo("true");

        // A wrong code does not switch it on; the answer says nothing more.
        String wrong = Totp.code(Totp.fromBase32(secret), Totp.stepOf(Instant.now()) + 5);
        MvcResult bad = post(base(admin[0]) + "/confirm", admin[2], json("code", wrong));
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(content(bad), "$.code")).isEqualTo("INVALID_TWO_FACTOR_CODE");
        assertThat(post(base(admin[0]) + "/confirm", admin[2], json("code", "12ab56")).getResponse().getStatus()).isEqualTo(400);

        // Starting again before the confirm replaces the secret.
        String second = read(content(post(base(admin[0]) + "/enrolment", admin[2], "{}")), "$.secret");
        assertThat(second).isNotEqualTo(secret);
        MvcResult ok = post(base(admin[0]) + "/confirm", admin[2], json("code", code(second, admin[0], false)));
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        List<String> codes = JsonPath.read(content(ok), "$.recoveryCodes");
        assertThat(codes).hasSize(10).doesNotHaveDuplicates().allMatch(c -> c.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"));
        assertThat(read(content(get(base(admin[0]), admin[2])), "$.enabled")).isEqualTo("true");
        assertThat(read(content(get(base(admin[0]), admin[2])), "$.recoveryCodesRemaining")).isEqualTo("10");

        // Only hashes are stored.
        List<String> hashes = jdbc.queryForList("select code_hash from admin_recovery_code where account_id = ?::uuid", String.class, admin[0]);
        assertThat(hashes).hasSize(10);
        for (String c : codes) {
            assertThat(hashes).doesNotContain(c).doesNotContain(c.replace("-", ""));
        }

        // Once on, enrolment cannot be started again, and a confirm has nothing to confirm.
        MvcResult again = post(base(admin[0]) + "/enrolment", admin[2], "{}");
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(content(again), "$.code")).isEqualTo("TWO_FACTOR_ALREADY_ENABLED");

        // Logged with ids only.
        assertThat(count("ADMIN_2FA_ENROLMENT_STARTED", admin[0])).isEqualTo(2);
        assertThat(count("ADMIN_2FA_ENABLED", admin[0])).isEqualTo(1);
        List<String> details = jdbc.queryForList("select coalesce(details::text, '') from activity_log where actor_account_id = ?::uuid and action like 'ADMIN_2FA%'",
                String.class, admin[0]);
        assertThat(String.join(" ", details)).doesNotContain(secret).doesNotContain(second);
    }

    private int count(String action, String accountId) {
        return jdbc.queryForObject("select count(*) from activity_log where action = ? and actor_account_id = ?::uuid", Integer.class, action, accountId);
    }

    @Test
    void enrolmentRoutesAreForTheAdminsOwnAccountOnly() throws Exception {
        String[] admin = newAdmin();
        String[] other = newAdmin();
        String userEmail = uniqueEmail();
        String user = registerVerifyAndLogin(userEmail);
        String userId = read(user, "$.accountId");
        String userToken = read(user, "$.accessToken");
        // A normal user, and an admin on someone else's account, are refused; nothing is created.
        assertThat(post(base(userId) + "/enrolment", userToken, "{}").getResponse().getStatus()).isEqualTo(403);
        assertThat(post(base(admin[0]) + "/enrolment", other[2], "{}").getResponse().getStatus()).isEqualTo(403);
        assertThat(get(base(admin[0]), other[2]).getResponse().getStatus()).isEqualTo(403);
        assertThat(post(base(admin[0]) + "/enrolment", null, "{}").getResponse().getStatus()).isEqualTo(401);
        assertThat(jdbc.queryForObject("select count(*) from admin_two_factor where account_id = ?::uuid", Integer.class, admin[0])).isZero();
        // Confirm without a started enrolment.
        MvcResult none = post(base(admin[0]) + "/confirm", admin[2], json("code", "123456"));
        assertThat(none.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(content(none), "$.code")).isEqualTo("TWO_FACTOR_NOT_STARTED");
    }

    @Test
    void adminRoutesNeedTwoFactorOnButTheEnrolmentRoutesDoNot() throws Exception {
        String[] admin = newAdmin();
        MvcResult blocked = get("/api/v1/admin/overview", admin[2]);
        assertThat(blocked.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(content(blocked), "$.code")).isEqualTo("ADMIN_2FA_REQUIRED");
        assertThat(get(base(admin[0]), admin[2]).getResponse().getStatus()).isEqualTo(200);
        // A started but unconfirmed enrolment does not open the admin routes.
        post(base(admin[0]) + "/enrolment", admin[2], "{}");
        assertThat(read(content(get("/api/v1/admin/overview", admin[2])), "$.code")).isEqualTo("ADMIN_2FA_REQUIRED");

        enrol(admin);
        assertThat(get("/api/v1/admin/overview", admin[2]).getResponse().getStatus()).isEqualTo(200);

        // A normal user still gets the plain 403, not the 2FA code.
        String user = registerVerifyAndLogin(uniqueEmail());
        MvcResult forbidden = get("/api/v1/admin/overview", read(user, "$.accessToken"));
        assertThat(forbidden.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(content(forbidden), "$.code")).isEqualTo("FORBIDDEN");
    }

    @Test
    void passwordSignInAnswersAChallengeAndTheCodeGivesTheTokens() throws Exception {
        String[] admin = newAdmin();
        // Before 2FA is on, an admin signs in as before.
        assertThat(read(content(login(admin[1], PASSWORD)), "$.result")).isEqualTo("SESSION");
        String[] enrolled = enrol(admin);
        int loginsBefore = count("ADMIN_LOGIN", admin[0]);

        String challenge = challengeFor(admin);
        // No ADMIN_LOGIN yet: no session has started.
        assertThat(count("ADMIN_LOGIN", admin[0])).isEqualTo(loginsBefore);
        // The challenge is not an access token.
        assertThat(get("/api/v1/accounts/" + admin[0], challenge).getResponse().getStatus()).isEqualTo(401);

        // Wrong code, malformed code, garbage challenge, and an access token used as the challenge: one and the same answer.
        String message = null;
        for (MvcResult r : List.of(verify(challenge, "000000"), verify(challenge, "abc"), verify("not-a-token", code(enrolled[0], admin[0], true)),
                verify(admin[2], code(enrolled[0], admin[0], true)))) {
            assertThat(r.getResponse().getStatus()).isIn(401, 400);
            if (r.getResponse().getStatus() == 401) {
                assertThat(read(content(r), "$.code")).isEqualTo("INVALID_TWO_FACTOR_CODE");
                message = message == null ? read(content(r), "$.message") : message;
                assertThat(read(content(r), "$.message")).isEqualTo(message);
            }
        }

        String good = code(enrolled[0], admin[0], true);
        MvcResult done = verify(challenge, good);
        assertThat(done.getResponse().getStatus()).as(content(done)).isEqualTo(200);
        String tokens = content(done);
        assertThat(read(tokens, "$.accountId")).isEqualTo(admin[0]);
        assertThat(get("/api/v1/admin/overview", read(tokens, "$.accessToken")).getResponse().getStatus()).isEqualTo(200);
        assertThat(count("ADMIN_LOGIN", admin[0])).isEqualTo(loginsBefore + 1);

        // The same code cannot be used again, not even on a new challenge, inside its window.
        MvcResult reused = verify(challengeFor(admin), good);
        assertThat(reused.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(content(reused), "$.code")).isEqualTo("INVALID_TWO_FACTOR_CODE");
        assertThat(read(content(reused), "$.message")).isEqualTo(message);

        // A new step works (time passed).
        assertThat(verify(challengeFor(admin), code(enrolled[0], admin[0], true)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void aRecoveryCodeWorksOnceAndIsLogged() throws Exception {
        String[] admin = newAdmin();
        String[] enrolled = enrol(admin);
        String recovery = enrolled[1].split(" ")[0];

        MvcResult first = verify(challengeFor(admin), recovery.toLowerCase());
        assertThat(first.getResponse().getStatus()).as(content(first)).isEqualTo(200);
        MvcResult second = verify(challengeFor(admin), recovery);
        assertThat(second.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(content(second), "$.code")).isEqualTo("INVALID_TWO_FACTOR_CODE");
        assertThat(count("ADMIN_2FA_RECOVERY_CODE_USED", admin[0])).isEqualTo(1);
        assertThat(read(content(get(base(admin[0]), read(content(first), "$.accessToken"))), "$.recoveryCodesRemaining")).isEqualTo("9");
        // Another recovery code still works, a made-up one does not.
        assertThat(verify(challengeFor(admin), "ABCDE-FGHJK").getResponse().getStatus()).isEqualTo(401);
        assertThat(verify(challengeFor(admin), enrolled[1].split(" ")[1]).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void googleSignInOfAnAdminAlsoAnswersAChallenge() throws Exception {
        String sub = sub();
        String email = uniqueEmail();
        String session = googleSignUp(sub, email);
        String id = read(session, "$.accountId");
        jdbc.update("update account set account_type = 'ADMIN' where id = ?::uuid", id);
        String[] admin = {id, email, read(session, "$.accessToken")};
        String[] enrolled = enrol(admin);

        MvcResult r = google(SocialTokens.google(sub, email).sign());
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(content(r), "$.result")).isEqualTo("TWO_FACTOR_REQUIRED");
        assertThat(content(r)).doesNotContain("accessToken").doesNotContain("refreshToken");
        MvcResult done = verify(read(content(r), "$.challengeToken"), code(enrolled[0], id, true));
        assertThat(done.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(content(done), "$.accountId")).isEqualTo(id);
    }

    @Test
    void aSuspendedAdminCannotFinishAChallenge() throws Exception {
        String[] admin = newAdmin();
        String[] enrolled = enrol(admin);
        String challenge = challengeFor(admin);
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", admin[0]);
        assertThat(verify(challenge, code(enrolled[0], admin[0], true)).getResponse().getStatus()).isEqualTo(401);
    }
}
