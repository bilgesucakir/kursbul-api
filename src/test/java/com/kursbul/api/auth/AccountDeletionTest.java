package com.kursbul.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.dto.auth.AuthResponse;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.support.AuthTestBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AccountDeletionTest extends AuthTestBase {

    @Autowired
    SessionService sessions;

    @Test
    void deleteWithPasswordRemovesTheAccountAndItsData() throws Exception {
        String email = uniqueEmail();
        String body = registerVerifyAndLogin(email);
        String id = read(body, "$.accountId");
        String access = read(body, "$.accessToken");
        // An activity log entry of this user (no foreign key: must be deleted explicitly).
        jdbc.update("insert into activity_log (occurred_at, actor_account_id, actor_role, action) values (now(), ?::uuid, 'USER', 'TEST_ACTION')", id);

        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, "{}"), access))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REAUTHENTICATION_REQUIRED"));
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, json("password", "WrongPassword123")), access))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REAUTHENTICATION_FAILED"));
        assertThat(accountCount(id)).isEqualTo(1);

        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, json("password", PASSWORD)), access)).andExpect(status().isNoContent());

        assertThat(accountCount(id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from auth_identity where account_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from refresh_token where account_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from one_time_code where account_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from consent_record where account_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from activity_log where actor_account_id = ?::uuid", Integer.class, id)).isZero();
        // The access token of a deleted account is useless, and so is logging in.
        mvc.perform(authed(getReq("/api/v1/accounts/" + id), access)).andExpect(status().isUnauthorized());
        assertThat(login(email, PASSWORD).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void soleProviderOwnerCannotDeleteUntilAnotherOwnerExists() throws Exception {
        String owner = registerVerifyAndLogin(uniqueEmail());
        String ownerId = read(owner, "$.accountId");
        String other = registerVerifyAndLogin(uniqueEmail());
        String otherId = read(other, "$.accountId");

        UUID planId = UUID.randomUUID();
        UUID providerId = UUID.randomUUID();
        jdbc.update("insert into plan (id, code, name) values (?, ?, 'Test plan')", planId, "test-" + planId);
        jdbc.update("insert into provider (id, provider_type, name, email, plan_id) values (?, 'CLUB', 'Test Club', 'club@example.test', ?)", providerId, planId);
        jdbc.update("insert into provider_member (provider_id, account_id, role) values (?, ?::uuid, 'OWNER')", providerId, ownerId);

        mvc.perform(authed(deleteJson("/api/v1/accounts/" + ownerId, json("password", PASSWORD)), read(owner, "$.accessToken")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOLE_PROVIDER_OWNER"));
        assertThat(accountCount(ownerId)).isEqualTo(1);

        // A STAFF member does not count as an owner ...
        jdbc.update("insert into provider_member (provider_id, account_id, role) values (?, ?::uuid, 'STAFF')", providerId, otherId);
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + ownerId, json("password", PASSWORD)), read(owner, "$.accessToken")))
                .andExpect(status().isConflict());
        // ... a second OWNER does.
        jdbc.update("update provider_member set role = 'OWNER' where account_id = ?::uuid", otherId);
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + ownerId, json("password", PASSWORD)), read(owner, "$.accessToken")))
                .andExpect(status().isNoContent());
        assertThat(accountCount(ownerId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from provider where id = ?", Integer.class, providerId)).isEqualTo(1);
    }

    @Test
    void accountWithoutPasswordConfirmsDeletionWithAnEmailCode() throws Exception {
        String email = uniqueEmail();
        UUID id = UUID.randomUUID();
        jdbc.update("insert into account (id, account_type, email, email_verified_at, first_name, last_name, birth_date, status) "
                + "values (?, 'USER', ?::citext, now(), 'Social', 'Person', date '1990-01-01', 'ACTIVE')", id, email);
        jdbc.update("insert into auth_identity (id, account_id, method, subject, provider_email) values (?, ?, 'GOOGLE', ?, ?::citext)",
                UUID.randomUUID(), id, "google-sub-" + id, email);
        AuthResponse session = sessions.startSession(id, null);
        String access = session.accessToken();

        mvc.perform(authed(postJson("/api/v1/accounts/" + id + "/deletion-code", "{}"), access)).andExpect(status().isAccepted());
        String code = mail.lastCode(email, OneTimeCodePurpose.DELETE_ACCOUNT).orElseThrow();
        String wrong = "000000".equals(code) ? "111111" : "000000";
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, json("code", wrong)), access))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OR_EXPIRED_CODE"));
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, "{}"), access)).andExpect(status().isBadRequest());
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, json("code", code)), access)).andExpect(status().isNoContent());
        assertThat(accountCount(id.toString())).isZero();
    }

    @Test
    void passwordAccountsDoNotGetADeletionCode() throws Exception {
        String body = registerVerifyAndLogin(uniqueEmail());
        mvc.perform(authed(postJson("/api/v1/accounts/" + read(body, "$.accountId") + "/deletion-code", "{}"), read(body, "$.accessToken")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PASSWORD_REAUTH_REQUIRED"));
    }

    @Test
    void unverifiedAccountMayDeleteItself() throws Exception {
        String body = registerAndLogin(uniqueEmail());
        String id = read(body, "$.accountId");
        mvc.perform(authed(deleteJson("/api/v1/accounts/" + id, json("password", PASSWORD)), read(body, "$.accessToken")))
                .andExpect(status().isNoContent());
        assertThat(accountCount(id)).isZero();
    }

    private int accountCount(String id) {
        return jdbc.queryForObject("select count(*) from account where id = ?::uuid", Integer.class, id);
    }
}
