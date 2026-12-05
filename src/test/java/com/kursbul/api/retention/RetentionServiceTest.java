package com.kursbul.api.retention;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.job.RetentionJob;
import com.kursbul.api.service.retention.RetentionService;
import com.kursbul.api.service.retention.RetentionService.Result;
import com.kursbul.api.support.AuthTestBase;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * The KVKK clean-up (doc 07): what is deleted, what is kept, the child rows, the batches, the one activity entry per run and the
 * switch of the job. The service is called directly; the batch size is 2 here so that every step loops more than once.
 * Everything old is inserted with SQL and carries fake data. Each test deletes its own old rows, so the tests do not depend on each other.
 */
@TestPropertySource(properties = "kursbul.retention.batch-size=2")
class RetentionServiceTest extends AuthTestBase {

    @Autowired
    private RetentionService retention;

    // ---------------------------------------------------------------- fixtures

    private UUID account() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into account (id, account_type, email, email_verified_at, first_name, last_name, birth_date, status) "
                + "values (?, 'USER', ?::citext, now(), 'Test', 'Person', date '1990-01-01', 'ACTIVE')", id, uniqueEmail());
        return id;
    }

    /** An application of the account; {@code ago} is an SQL interval like {@code '3 years'}, or null for "no final status time". */
    private UUID application(UUID account, String status, String ago, String updatedAgo) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into application (id, course_name_snapshot, provider_name_snapshot, account_id, status, applicant_first_name, "
                + "applicant_last_name, applicant_birth_date, applicant_gender, relationship, final_status_at, updated_at) "
                + "values (?, 'Kurs', 'Kulüp', ?, ?, 'Ada', 'Test', date '2015-01-01', 'FEMALE', 'CHILD', "
                + (ago == null ? "null" : "now() - interval '" + ago + "'") + ", now() - interval '" + updatedAgo + "')", id, account, status);
        return id;
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private boolean exists(String table, UUID id) {
        return count("select count(*) from " + table + " where id = ?", id) == 1;
    }

    private UUID provider() {
        UUID planId = UUID.randomUUID();
        UUID providerId = UUID.randomUUID();
        jdbc.update("insert into plan (id, code, name) values (?, ?, 'Test plan')", planId, "test-" + planId);
        jdbc.update("insert into provider (id, provider_type, name, email, plan_id) values (?, 'CLUB', 'Test Club', 'club@example.test', ?)", providerId, planId);
        return providerId;
    }

    private UUID conversation(UUID provider, UUID user, String createdAgo, String lastMessageAgo, int messages) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into conversation (id, provider_id, user_account_id, started_by, last_message_at, created_at) values (?, ?, ?, 'USER', "
                + (lastMessageAgo == null ? "null" : "now() - interval '" + lastMessageAgo + "'") + ", now() - interval '" + createdAgo + "')", id, provider, user);
        for (int i = 0; i < messages; i++) {
            jdbc.update("insert into message (id, conversation_id, sender_side, body) values (?, ?, 'USER', 'hello')", UUID.randomUUID(), id);
        }
        jdbc.update("insert into conversation_read_state (conversation_id, account_id, last_read_at) values (?, ?, now())", id, user);
        return id;
    }

    // ---------------------------------------------------------------- applications

    @Test
    void endedApplicationsAreDeletedTwoYearsAfterTheyEndedWithTheirChildRowsAndNothingElse() throws Exception {
        UUID user = account();
        UUID rejected = application(user, "REJECTED", "3 years", "3 years");
        UUID withdrawn = application(user, "WITHDRAWN", "2 years 1 day", "2 years 1 day");
        UUID courseGone = application(user, "COURSE_DELETED", null, "25 months"); // no final_status_at: updated_at counts
        UUID youngRejected = application(user, "REJECTED", "23 months", "23 months");
        UUID accepted = application(user, "ACCEPTED", null, "5 years");
        UUID left = application(user, "LEFT", "3 years", "3 years");
        UUID removed = application(user, "REMOVED", "3 years", "3 years");
        UUID open = application(user, "SUBMITTED", null, "5 years");
        // Child rows of a deleted application, and a log entry about it (the log has no foreign key).
        jdbc.update("insert into application_health (application_id, height_cm, weight_kg, has_support_needs, support_needs_text) values (?, 140, 35.5, true, 'v1:xx')", rejected);
        jdbc.update("insert into consent_record (id, account_id, application_id, consent_type, text_version, given_at) values (?, ?, ?, 'HEALTH_DATA', '2026-12', now())",
                UUID.randomUUID(), user, rejected);
        jdbc.update("insert into activity_log (occurred_at, actor_role, action, target_type, target_id) values (now(), 'USER', 'APPLICATION_SUBMITTED', 'APPLICATION', ?)", rejected);
        jdbc.update("insert into activity_log (occurred_at, actor_role, action, target_type, target_id) values (now(), 'USER', 'APPLICATION_SUBMITTED', 'APPLICATION', ?)", accepted);

        Result result = retention.run(Instant.now());

        assertThat(result.applications()).isEqualTo(3);
        for (UUID gone : new UUID[] {rejected, withdrawn, courseGone}) {
            assertThat(exists("application", gone)).as("deleted " + gone).isFalse();
        }
        for (UUID kept : new UUID[] {youngRejected, accepted, left, removed, open}) {
            assertThat(exists("application", kept)).as("kept " + kept).isTrue();
        }
        assertThat(count("select count(*) from application_health where application_id = ?", rejected)).isZero();
        assertThat(count("select count(*) from consent_record where application_id = ?", rejected)).isZero();
        assertThat(count("select count(*) from activity_log where target_type = 'APPLICATION' and target_id = ?", rejected)).isZero();
        assertThat(count("select count(*) from activity_log where target_type = 'APPLICATION' and target_id = ?", accepted)).isEqualTo(1);
        assertThat(count("select count(*) from account where id = ?", user)).isEqualTo(1);
    }

    @Test
    void aBigBacklogIsDeletedInSeveralBatches() throws Exception {
        UUID user = account();
        for (int i = 0; i < 5; i++) {
            application(user, i % 2 == 0 ? "REJECTED" : "WITHDRAWN", "3 years", "3 years");
            jdbc.update("insert into notification (id, account_id, type, created_at) values (?, ?, 'NEW_MESSAGE', now() - interval '100 days')", UUID.randomUUID(), user);
        }
        Result result = retention.run(Instant.now());
        assertThat(result.applications()).isEqualTo(5);
        assertThat(result.notifications()).isEqualTo(5);
        assertThat(count("select count(*) from application where account_id = ?", user)).isZero();
        assertThat(count("select count(*) from notification where account_id = ?", user)).isZero();
    }

    // ---------------------------------------------------------------- notifications, log, codes

    @Test
    void notificationsAreDeletedNinetyDaysAfterCreation() throws Exception {
        UUID user = account();
        UUID old = UUID.randomUUID();
        UUID young = UUID.randomUUID();
        jdbc.update("insert into notification (id, account_id, type, created_at) values (?, ?, 'NEW_MESSAGE', now() - interval '91 days')", old, user);
        jdbc.update("insert into notification (id, account_id, type, created_at) values (?, ?, 'NEW_MESSAGE', now() - interval '89 days')", young, user);

        assertThat(retention.run(Instant.now()).notifications()).isEqualTo(1);

        assertThat(exists("notification", old)).isFalse();
        assertThat(exists("notification", young)).isTrue();
    }

    @Test
    void activityLogEntriesAreDeletedTwoYearsAfterTheyWereWritten() throws Exception {
        jdbc.update("insert into activity_log (occurred_at, actor_role, action) values (now() - interval '2 years 1 day', 'SYSTEM', 'RETENTION_TEST_OLD')");
        jdbc.update("insert into activity_log (occurred_at, actor_role, action) values (now() - interval '23 months', 'SYSTEM', 'RETENTION_TEST_YOUNG')");

        assertThat(retention.run(Instant.now()).activityLog()).isEqualTo(1);

        assertThat(count("select count(*) from activity_log where action = 'RETENTION_TEST_OLD'")).isZero();
        assertThat(count("select count(*) from activity_log where action = 'RETENTION_TEST_YOUNG'")).isEqualTo(1);
    }

    @Test
    void chatThreadsAreDeletedTwoYearsAfterTheLastMessageWithTheirMessages() throws Exception {
        UUID provider = provider();
        UUID oldThread = conversation(provider, account(), "3 years", "2 years 10 days", 3);
        // Started long ago, but written in recently: it stays.
        UUID livelyThread = conversation(provider, account(), "3 years", "1 day", 2);
        UUID youngThread = conversation(provider, account(), "1 day", "1 day", 1);
        // A thread without a last message time counts from its creation.
        UUID emptyOld = conversation(provider, account(), "3 years", null, 0);

        Result result = retention.run(Instant.now());

        assertThat(result.chatThreads()).isEqualTo(2);
        assertThat(result.chatMessages()).isEqualTo(3);
        assertThat(exists("conversation", oldThread)).isFalse();
        assertThat(exists("conversation", emptyOld)).isFalse();
        assertThat(count("select count(*) from message where conversation_id = ?", oldThread)).isZero();
        assertThat(count("select count(*) from conversation_read_state where conversation_id = ?", oldThread)).isZero();
        assertThat(exists("conversation", livelyThread)).isTrue();
        assertThat(count("select count(*) from message where conversation_id = ?", livelyThread)).isEqualTo(2);
        assertThat(exists("conversation", youngThread)).isTrue();
    }

    @Test
    void expiredOneTimeCodesGoWithTheAddressStoredWithThem() throws Exception {
        UUID user = account();
        UUID expiredLongAgo = UUID.randomUUID();
        UUID expiredJustNow = UUID.randomUUID();
        UUID valid = UUID.randomUUID();
        String sql = "insert into one_time_code (id, account_id, purpose, code_hash, expires_at, new_email) values (?, ?, 'EMAIL_CHANGE_NEW', 'h', now() + interval '%s', 'pending@example.test')";
        jdbc.update(String.format(sql, "-2 days"), expiredLongAgo, user);
        jdbc.update(String.format(sql, "-1 hour"), expiredJustNow, user);
        jdbc.update(String.format(sql, "10 minutes"), valid, user);

        assertThat(retention.run(Instant.now()).expiredCodes()).isEqualTo(1);

        assertThat(exists("one_time_code", expiredLongAgo)).isFalse();
        assertThat(exists("one_time_code", expiredJustNow)).isTrue();
        assertThat(exists("one_time_code", valid)).isTrue();
    }

    // ---------------------------------------------------------------- the run itself

    @Test
    void everyRunWritesOneSystemEntryWithCountsOnly() throws Exception {
        UUID user = account();
        application(user, "REJECTED", "3 years", "3 years");
        long before = count("select count(*) from activity_log where action = 'RETENTION_RUN'");

        Result result = retention.run(Instant.now());

        assertThat(count("select count(*) from activity_log where action = 'RETENTION_RUN'")).isEqualTo(before + 1);
        String details = jdbc.queryForObject("select details::text from activity_log where action = 'RETENTION_RUN' order by id desc limit 1", String.class);
        assertThat(details).contains("\"applications\": 1").contains("\"notifications\"").contains("\"activityLog\"").contains("\"chatThreads\"")
                .contains("\"chatMessages\"").contains("\"expiredCodes\"").doesNotContain("@").doesNotContain("failedSteps");
        assertThat(jdbc.queryForObject("select actor_role || '|' || coalesce(actor_account_id::text, 'none') || '|' || coalesce(provider_id::text, 'none') "
                + "|| '|' || coalesce(subject_account_id::text, 'none') from activity_log where action = 'RETENTION_RUN' order by id desc limit 1", String.class))
                .isEqualTo("SYSTEM|none|none|none");
        assertThat(result.failedSteps()).isZero();
    }

    @Test
    void aRunWithNothingToDeleteStillWritesItsEntry() throws Exception {
        retention.run(Instant.now()); // clears whatever other tests left
        long before = count("select count(*) from activity_log where action = 'RETENTION_RUN'");
        Result result = retention.run(Instant.now());
        assertThat(result).isEqualTo(new Result(0, 0, 0, 0, 0, 0, 0));
        assertThat(count("select count(*) from activity_log where action = 'RETENTION_RUN'")).isEqualTo(before + 1);
    }

    @Test
    void theGivenNowDecidesWhatIsOld() throws Exception {
        UUID user = account();
        UUID notification = UUID.randomUUID();
        jdbc.update("insert into notification (id, account_id, type, created_at) values (?, ?, 'NEW_MESSAGE', now() - interval '10 days')", notification, user);
        assertThat(retention.run(Instant.now()).notifications()).isZero();
        assertThat(exists("notification", notification)).isTrue();
        // Eighty days later the same row is older than 90 days.
        assertThat(retention.run(Instant.now().plus(java.time.Duration.ofDays(81))).notifications()).isGreaterThanOrEqualTo(1);
        assertThat(exists("notification", notification)).isFalse();
    }

    @Autowired
    private org.springframework.context.ApplicationContext context;

    @Test
    void theNightlyJobDoesNotExistUnlessTheJobsSwitchIsOn() {
        assertThat(context.getBeanNamesForType(RetentionJob.class)).isEmpty();
    }
}
