package com.kursbul.api.service.export;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.dto.stats.StatsPeriod;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The summary report as a PDF (doc 10 section 2, doc 24): title page, funnel, applications and acceptance, rejection
 * reasons, retention, demand highlights and price context, as plain tables (the funnel has simple bars). It is built only
 * from the aggregate stats responses; it never receives an applicant, a guardian or an account, so it holds no personal
 * data and can be shared with a board, a sponsor or a municipality (and, later, be emailed).
 * <p>Text is set in the built-in Helvetica with the Cp1254 (Turkish) encoding, so the Turkish letters need no font file.
 */
public interface SummaryReportService {

    ExportFile summary(UUID providerId, LocalDate from, LocalDate to);

    /**
     * The same PDF for the monthly email job (doc 24): no caller, no rate limit and no export log entry (the job writes its
     * own). Passes the same plan gating point as a download. The period is chosen by the job (a whole calendar month).
     */
    ExportFile summaryForJob(UUID providerId, StatsPeriod period);
}
