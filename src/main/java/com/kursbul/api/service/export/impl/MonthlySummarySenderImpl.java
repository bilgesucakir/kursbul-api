package com.kursbul.api.service.export.impl;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.mail.MonthlySummaryEmail;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.export.MonthlySummarySender;
import com.kursbul.api.service.export.MonthlySummaryService;
import com.kursbul.api.service.export.SummaryReportService;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Clock;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends one provider's monthly summary, in one transaction: claims the (provider, month) row, builds the PDF, emails it to the
 * provider's OWNER accounts and writes the activity log entry. If nothing could be delivered the exception rolls the claim back,
 * so the next run tries again. A separate bean from {@link MonthlySummaryService} so each provider gets its own transaction.
 * <p>Recipients: the OWNER members whose account is ACTIVE and has a verified email. Staff and the public contact email of the
 * provider never get it.
 */
@Service
public class MonthlySummarySenderImpl implements MonthlySummarySender {

    private static final Logger log = LoggerFactory.getLogger(MonthlySummarySenderImpl.class);

    private final JdbcTemplate jdbc;
    private final SummaryReportService reports;
    private final EmailSender mail;
    private final ActivityLogService activity;
    private final Clock clock;

    public MonthlySummarySenderImpl(JdbcTemplate jdbc, SummaryReportService reports, EmailSender mail, ActivityLogService activity, Clock clock) {
        this.jdbc = jdbc;
        this.reports = reports;
        this.mail = mail;
        this.activity = activity;
        this.clock = clock;
    }

    /** An owner to mail: the address is used only to deliver and never logged. */
    private record Recipient(String email, AccountLanguage language) {
        @Override
        public String toString() {
            return "Recipient[hidden]";
        }
    }

    /** @return true when the report was sent, false when there was nothing to do (already sent, or no owner to send to) */
    @Override
    @Transactional
    public boolean send(UUID providerId, YearMonth month) {
        List<Recipient> recipients = jdbc.query("""
                select a.email::text as email, a.language from provider_member m join account a on a.id = m.account_id
                where m.provider_id = ? and m.role = 'OWNER' and a.status = 'ACTIVE' and a.email_verified_at is not null
                order by m.created_at, a.id
                """, (rs, i) -> new Recipient(rs.getString("email"), AccountLanguage.valueOf(rs.getString("language"))), providerId);
        if (recipients.isEmpty()) {
            return false;
        }
        // The claim: the primary key makes a second run (or a second instance, which waits for our commit) insert nothing.
        int claimed = jdbc.update("insert into monthly_summary_sent (provider_id, month, sent_at) values (?, ?, ?) on conflict do nothing",
                providerId, java.sql.Date.valueOf(month.atDay(1)), java.sql.Timestamp.from(clock.instant()));
        if (claimed == 0) {
            return false;
        }

        ExportFile pdf = reports.summaryForJob(providerId, new StatsPeriod(month.atDay(1), month.atEndOfMonth()));
        int delivered = 0;
        RuntimeException lastFailure = null;
        for (Recipient to : recipients) {
            try {
                // Each owner gets the mail text in their own language (the PDF is the same Turkish report for everyone).
                mail.sendMonthlySummary(new MonthlySummaryEmail(providerId, to.email(), month, pdf.fileName(), pdf.bytes(), to.language()));
                delivered++;
            } catch (RuntimeException e) {
                lastFailure = e;
                log.error("Monthly summary mail failed for provider {}: {}", providerId, e.getClass().getSimpleName());
            }
        }
        if (delivered == 0) {
            throw lastFailure; // rolls the claim back; the next run tries again
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("month", month.toString());
        details.put("recipients", delivered);
        activity.record(null, ActorRole.SYSTEM, providerId, null, ActivityActions.MONTHLY_SUMMARY_SENT,
                ActivityActions.TARGET_PROVIDER, providerId, details);
        return true;
    }
}
