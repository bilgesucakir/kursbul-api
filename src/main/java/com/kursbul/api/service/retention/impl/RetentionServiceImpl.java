package com.kursbul.api.service.retention.impl;

import com.kursbul.api.config.RetentionProperties;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.job.RetentionJob;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.retention.RetentionService;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The KVKK clean-up (doc 07, "Retention"): hard-deletes old personal data. Not scheduled here: {@link RetentionJob} calls
 * {@link #run()} every night; tests call {@link #run(Instant)} with a "now" of their own.
 * <ul>
 *   <li><b>Ended applications</b> (REJECTED, WITHDRAWN, COURSE_DELETED) 2 years after {@code final_status_at}, with their
 *       health, consent and activity log rows. ACCEPTED, LEFT and REMOVED ones are the user's course history and are never
 *       deleted here (they go with the account).</li>
 *   <li><b>Notifications</b> 90 days after creation.</li>
 *   <li><b>Activity log</b> 2 years after the entry was written.</li>
 *   <li><b>Chat threads</b> with their messages and read marks, 2 years after the last message.</li>
 *   <li><b>Expired one-time codes</b> one day after they expired (so a pending new email address does not stay).</li>
 * </ul>
 * Every statement deletes at most {@code batchSize} rows in its own transaction and is repeated until nothing is left, so a big
 * backlog never holds one long transaction or lock. A failing step is logged (type only) and the others still run. Only counts
 * are logged and written to the activity log (one entry per run, actor role SYSTEM): never an id, a name or a value of a row.
 * Safe on several instances: the deletes are plain cutoffs.
 */
@Service
public class RetentionServiceImpl implements RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionServiceImpl.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final RetentionProperties props;
    private final ActivityLogService activity;
    private final Clock clock;

    public RetentionServiceImpl(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactions, RetentionProperties props,
                                ActivityLogService activity, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.props = props;
        this.activity = activity;
        this.clock = clock;
    }

    /** The nightly run, with the real clock. */
    @Override
    public Result run() {
        return run(clock.instant());
    }

    /** Deletes everything older than the retention periods as seen from {@code now}. */
    @Override
    public Result run(Instant now) {
        int[] counts = new int[6];
        int[] failed = {0};
        step(failed, () -> counts[0] = endedApplications(now));
        step(failed, () -> counts[1] = notifications(now));
        step(failed, () -> counts[2] = activityLog(now));
        step(failed, () -> {
            int[] chat = chatThreads(now);
            counts[3] = chat[0];
            counts[4] = chat[1];
        });
        step(failed, () -> counts[5] = expiredCodes(now));
        Result result = new Result(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5], failed[0]);

        // One entry per run, counts only (doc 11). Written in its own transaction, after the deletes.
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("applications", result.applications());
        details.put("notifications", result.notifications());
        details.put("activityLog", result.activityLog());
        details.put("chatThreads", result.chatThreads());
        details.put("chatMessages", result.chatMessages());
        details.put("expiredCodes", result.expiredCodes());
        if (result.failedSteps() > 0) {
            details.put("failedSteps", result.failedSteps());
        }
        tx.executeWithoutResult(s -> activity.record(null, ActorRole.SYSTEM, null, null, ActivityActions.RETENTION_RUN, null, null, details));
        log.info("Retention run: {} applications, {} notifications, {} activity log entries, {} chat threads ({} messages), {} expired codes, {} failed steps",
                result.applications(), result.notifications(), result.activityLog(), result.chatThreads(), result.chatMessages(),
                result.expiredCodes(), result.failedSteps());
        return result;
    }

    private void step(int[] failed, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            failed[0]++;
            // The type only: database messages can hold row values.
            log.error("Retention step failed: {}", e.getClass().getSimpleName());
        }
    }

    // ---------------------------------------------------------------- the steps

    private int endedApplications(Instant now) {
        OffsetDateTime cutoff = cutoff(now, props.endedApplications());
        int total = 0;
        int n;
        do {
            n = tx.execute(s -> {
                List<UUID> ids = jdbc.queryForList("""
                        select id from application
                        where status in ('REJECTED', 'WITHDRAWN', 'COURSE_DELETED')
                          and (final_status_at < :cutoff or (final_status_at is null and updated_at < :cutoff))
                        order by id limit :n
                        """, params(cutoff), UUID.class);
                if (ids.isEmpty()) {
                    return 0;
                }
                MapSqlParameterSource p = new MapSqlParameterSource("ids", ids);
                // The log has no foreign key to the application: delete its entries about these applications explicitly (doc 12, deletion map).
                jdbc.update("delete from activity_log where target_type = 'APPLICATION' and target_id in (:ids)", p);
                // application_health and the consent rows of the application go through ON DELETE CASCADE.
                return jdbc.update("delete from application where id in (:ids)", p);
            });
            total += n;
        } while (n >= props.batchSize());
        return total;
    }

    private int notifications(Instant now) {
        return batched("delete from notification where id in (select id from notification where created_at < :cutoff order by created_at limit :n)",
                cutoff(now, props.notifications()));
    }

    private int activityLog(Instant now) {
        return batched("delete from activity_log where id in (select id from activity_log where occurred_at < :cutoff order by occurred_at limit :n)",
                cutoff(now, props.activityLog()));
    }

    private int expiredCodes(Instant now) {
        return batched("delete from one_time_code where id in (select id from one_time_code where expires_at < :cutoff order by expires_at limit :n)",
                cutoff(now, props.expiredCodes()));
    }

    /** @return {threads deleted, messages deleted with them} */
    private int[] chatThreads(Instant now) {
        OffsetDateTime cutoff = cutoff(now, props.chatThreads());
        int threads = 0;
        int messages = 0;
        int n;
        do {
            int[] done = tx.execute(s -> {
                List<UUID> ids = jdbc.queryForList(
                        "select id from conversation where coalesce(last_message_at, created_at) < :cutoff order by id limit :n", params(cutoff), UUID.class);
                if (ids.isEmpty()) {
                    return new int[] {0, 0};
                }
                MapSqlParameterSource p = new MapSqlParameterSource("ids", ids);
                Integer m = jdbc.queryForObject("select count(*) from message where conversation_id in (:ids)", p, Integer.class);
                // Messages and read marks go through ON DELETE CASCADE.
                int t = jdbc.update("delete from conversation where id in (:ids)", p);
                return new int[] {t, m == null ? 0 : m};
            });
            n = done[0];
            threads += done[0];
            messages += done[1];
        } while (n >= props.batchSize());
        return new int[] {threads, messages};
    }

    /** Runs one "delete ... limit :n" statement in its own transaction until a batch comes back short. */
    private int batched(String sql, OffsetDateTime cutoff) {
        return loop(() -> tx.execute(s -> jdbc.update(sql, params(cutoff))));
    }

    private int loop(IntSupplier batch) {
        int total = 0;
        int n;
        do {
            n = batch.getAsInt();
            total += n;
        } while (n >= props.batchSize());
        return total;
    }

    private MapSqlParameterSource params(OffsetDateTime cutoff) {
        return new MapSqlParameterSource().addValue("cutoff", cutoff).addValue("n", props.batchSize());
    }

    /** {@code now} minus the period, counted on the Europe/Istanbul calendar, as a timestamptz parameter. */
    private static OffsetDateTime cutoff(Instant now, Period period) {
        return ZonedDateTime.ofInstant(now, StatsDays.ZONE).minus(period).toInstant().atOffset(ZoneOffset.UTC);
    }
}
