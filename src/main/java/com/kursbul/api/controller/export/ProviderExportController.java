package com.kursbul.api.controller.export;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.service.export.ApplicantExportService;
import com.kursbul.api.service.export.StatsExportService;
import com.kursbul.api.service.export.SummaryReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Provider exports (doc 10 section 2, doc 24): the applicant list (Excel), the raw stats (Excel) and the summary report
 * (PDF). OWNER and STAFF of the provider only (an admin gets 403, as on the application routes). Synchronous downloads:
 * the answer is the file, with a content type, an {@code attachment} disposition and an ASCII-only file name, and it
 * is never cached. Errors are the usual JSON bodies. No {@code produces} on purpose: it would turn a JSON error into a 406.
 */
@Tag(name = "Exports (provider)", description = "Excel and PDF downloads for a provider")
@RestController
@RequestMapping("/api/v1/providers/{providerId}")
public class ProviderExportController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final ApplicantExportService applicants;
    private final StatsExportService stats;
    private final SummaryReportService summary;

    public ProviderExportController(ApplicantExportService applicants, StatsExportService stats, SummaryReportService summary) {
        this.applicants = applicants;
        this.stats = stats;
        this.summary = summary;
    }

    @Operation(summary = "Applicant / student list of one course as .xlsx. acknowledgeKvkk=true is required (400 KVKK_ACKNOWLEDGEMENT_REQUIRED); "
            + "health fields only with includeHealth=true; statuses = comma separated, default all; 30 exports an hour per account")
    @GetMapping("/courses/{courseId}/exports/applicants.xlsx")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> applicants(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                             @RequestParam(required = false) List<ApplicationStatus> statuses,
                                             @RequestParam(defaultValue = "false") boolean includeHealth,
                                             @RequestParam(defaultValue = "false") boolean acknowledgeKvkk) {
        EnumSet<ApplicationStatus> set = statuses == null || statuses.isEmpty() ? null : EnumSet.copyOf(statuses);
        return download(applicants.applicants(providerId, courseId, set, includeHealth, acknowledgeKvkk));
    }

    @Operation(summary = "The dashboard numbers as .xlsx: course overview, funnel per course and month, applications, who applies (groups under 5 shown as \"<5\")")
    @GetMapping("/exports/stats.xlsx")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> stats(@PathVariable UUID providerId,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return download(stats.stats(providerId, from, to));
    }

    @Operation(summary = "The summary report as .pdf: funnel, applications and acceptance, rejection reasons, retention, demand, price context. No personal data")
    @GetMapping("/exports/summary.pdf")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> summary(@PathVariable UUID providerId,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return download(summary.summary(providerId, from, to));
    }

    private static ResponseEntity<byte[]> download(ExportFile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }
}
