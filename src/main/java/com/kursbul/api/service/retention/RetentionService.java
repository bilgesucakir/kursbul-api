package com.kursbul.api.service.retention;

import com.kursbul.api.job.RetentionJob;
import java.time.Instant;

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
public interface RetentionService {

    /** What one run deleted. {@code failedSteps} is the number of steps that threw (their rows stay for the next night). */
    record Result(int applications, int notifications, int activityLog, int chatThreads, int chatMessages, int expiredCodes, int failedSteps) {
    }

    /** The nightly run, with the real clock. */
    Result run();

    /** Deletes everything older than the retention periods as seen from {@code now}. */
    Result run(Instant now);
}
