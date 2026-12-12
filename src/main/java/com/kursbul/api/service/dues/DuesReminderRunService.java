package com.kursbul.api.service.dues;

import com.kursbul.api.job.DuesReminderJob;
import java.time.LocalDate;

/**
 * The daily payment reminders of MONTHLY courses (doc 33 section 17): finds the courses whose reminder falls on the day and the students that have no
 * record for the month, and hands each one to the notifier in its own transaction. Not scheduled here: {@link DuesReminderJob} calls it; tests call
 * {@link #run(LocalDate)} with a fixed day.
 */
public interface DuesReminderRunService {

    /**
     * What one run did. {@code courses}: courses whose reminder fell on the day (and whose provider has the entitlement); {@code candidates}: students
     * without a record for the month; {@code sent}: reminders delivered; {@code skipped}: already sent before, or nobody to reach; {@code failed}: errors.
     */
    record Result(LocalDate day, int courses, int candidates, int sent, int skipped, int failed) {
    }

    /** Runs for today in Europe/Istanbul (the injected clock). */
    Result runToday();

    /** Runs for the given day (a Turkish calendar day). */
    Result run(LocalDate today);
}
