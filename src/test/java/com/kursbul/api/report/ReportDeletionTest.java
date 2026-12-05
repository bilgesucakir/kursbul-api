package com.kursbul.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.listener.report.ReportDeletionListener;
import com.kursbul.api.support.ApplicationTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Reports a person filed go with the person; closed ones stay only as the admin's resolution history without the reporter. */
class ReportDeletionTest extends ApplicationTestBase {

    @Test
    void deletingTheReporterDeletesOpenReportsAndStripsClosedOnesOfEverythingPersonal() throws Exception {
        Org org = org();
        Login reporter = plainUser();
        Login bystander = plainUser();
        Login admin = admin();
        String base = "/api/v1/accounts/" + reporter.accountId() + "/reports";
        String open = read(mvc.perform(authed(postJson(base, toJson(Map.of("targetType", "PROVIDER", "targetId", org.providerId(), "reason", "Open and personal"))), reporter.token()))
                .andReturn().getResponse().getContentAsString(), "$.id");
        UUID closed = UUID.randomUUID();
        jdbc.update("insert into report (id, reporter_account_id, target_type, target_id, reason, status, resolved_by, resolved_at) "
                + "values (?, ?::uuid, 'COURSE', ?, 'Closed and personal', 'RESOLVED', ?::uuid, now())", closed, reporter.accountId(), UUID.randomUUID(), admin.accountId());
        UUID others = UUID.randomUUID();
        jdbc.update("insert into report (id, reporter_account_id, target_type, target_id, reason, status) values (?, ?::uuid, 'PROVIDER', ?, 'Not mine', 'OPEN')",
                others, bystander.accountId(), UUID.fromString(org.providerId()));

        mvc.perform(authed(MockMvcRequestBuilders.delete("/api/v1/accounts/" + reporter.accountId())
                .contentType("application/json").content(json("password", PASSWORD)), reporter.token())).andReturn();

        assertThat(jdbc.queryForObject("select count(*) from account where id = ?::uuid", Integer.class, reporter.accountId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from report where id = ?::uuid", Integer.class, open)).isZero();
        assertThat(jdbc.queryForMap("select reporter_account_id, reason, status, resolved_by from report where id = ?", closed))
                .containsEntry("reporter_account_id", null).containsEntry("reason", ReportDeletionListener.REMOVED_REASON).containsEntry("status", "RESOLVED")
                .containsEntry("resolved_by", UUID.fromString(admin.accountId()));
        // Somebody else's report is untouched.
        assertThat(jdbc.queryForObject("select reason from report where id = ?", String.class, others)).isEqualTo("Not mine");
    }

    @Test
    void reportsAboutTheDeletedAccountAreNotTouched() throws Exception {
        Org org = org();
        Login reporter = plainUser();
        mvc.perform(authed(postJson("/api/v1/accounts/" + reporter.accountId() + "/reports",
                toJson(Map.of("targetType", "PROVIDER", "targetId", org.providerId(), "reason", "About the club"))), reporter.token())).andReturn();
        // The club's manager deletes their own account: the report about the provider stays for the admin.
        mvc.perform(authed(MockMvcRequestBuilders.delete("/api/v1/accounts/" + org.staff().accountId())
                .contentType("application/json").content(json("password", PASSWORD)), org.staff().token())).andReturn();
        assertThat(jdbc.queryForObject("select count(*) from report where target_id = ?::uuid and reporter_account_id = ?::uuid", Integer.class,
                org.providerId(), reporter.accountId())).isEqualTo(1);
    }
}
