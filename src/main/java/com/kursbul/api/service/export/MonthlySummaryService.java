package com.kursbul.api.service.export;

import com.kursbul.api.job.MonthlySummaryJob;
import java.time.YearMonth;

/**
 * The monthly summary email (doc 24, "Monthly emailed summary"): finds the providers that should get last month's report and
 * hands each one to {@link MonthlySummarySender} in its own transaction, so one failing provider never stops the others.
 * Not scheduled here: {@link MonthlySummaryJob} calls it; tests call it directly.
 * <p>A provider is due when it is active, has the setting on, has at least one published or archived course, no row in
 * {@code monthly_summary_sent} for the month yet (a rerun does not resend) and an owner to send to (checked by the sender).
 */
public interface MonthlySummaryService {

    /** What one run did, in provider counts. */
    record Result(YearMonth month, int sent, int skipped, int failed) {
    }

    /** The calendar month before today (Europe/Istanbul). */
    YearMonth previousMonth();

    Result runForPreviousMonth();

    /** Sends the report of {@code month} to every provider that is due and has not had it yet. */
    Result run(YearMonth month);
}
