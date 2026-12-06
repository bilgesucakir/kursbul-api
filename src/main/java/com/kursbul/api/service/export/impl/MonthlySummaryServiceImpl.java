package com.kursbul.api.service.export.impl;

import com.kursbul.api.job.MonthlySummaryJob;
import com.kursbul.api.service.export.MonthlySummarySender;
import com.kursbul.api.service.export.MonthlySummaryService;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The monthly summary email (doc 24, "Monthly emailed summary"): finds the providers that should get last month's report and
 * hands each one to {@link MonthlySummarySender} in its own transaction, so one failing provider never stops the others.
 * Not scheduled here: {@link MonthlySummaryJob} calls it; tests call it directly.
 * <p>A provider is due when it is active, has the setting on, has at least one published or archived course, no row in
 * {@code monthly_summary_sent} for the month yet (a rerun does not resend) and an owner to send to (checked by the sender).
 */
@Service
public class MonthlySummaryServiceImpl implements MonthlySummaryService {

    private static final Logger log = LoggerFactory.getLogger(MonthlySummaryServiceImpl.class);

    private final JdbcTemplate jdbc;
    private final MonthlySummarySender sender;
    private final Clock clock;

    public MonthlySummaryServiceImpl(JdbcTemplate jdbc, MonthlySummarySender sender, Clock clock) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.clock = clock;
    }

    /** The calendar month before today (Europe/Istanbul). */
    @Override
    public YearMonth previousMonth() {
        return YearMonth.from(StatsDays.today(clock)).minusMonths(1);
    }

    @Override
    public Result runForPreviousMonth() {
        return run(previousMonth());
    }

    /** Sends the report of {@code month} to every provider that is due and has not had it yet. */
    @Override
    public Result run(YearMonth month) {
        List<UUID> due = jdbc.queryForList("""
                select p.id from provider p
                where p.active and p.monthly_summary_email
                  and exists (select 1 from course c where c.provider_id = p.id and c.status in ('PUBLISHED', 'ARCHIVED'))
                  and not exists (select 1 from monthly_summary_sent s where s.provider_id = p.id and s.month = ?)
                order by p.id
                """, UUID.class, java.sql.Date.valueOf(month.atDay(1)));
        int sent = 0;
        int skipped = 0;
        int failed = 0;
        for (UUID providerId : due) {
            try {
                if (sender.send(providerId, month)) {
                    sent++;
                } else {
                    skipped++;
                }
            } catch (com.kursbul.api.exception.ApiException e) {
                // The plan has no PDF report (doc 27): nothing to send, not a failure.
                skipped++;
            } catch (RuntimeException e) {
                failed++;
                // The provider id and the exception type only: messages can hold addresses or row values.
                log.error("Monthly summary failed for provider {}: {}", providerId, e.getClass().getSimpleName());
            }
        }
        log.info("Monthly summary {}: {} sent, {} skipped, {} failed", month, sent, skipped, failed);
        return new Result(month, sent, skipped, failed);
    }
}
