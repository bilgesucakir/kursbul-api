package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.admin.AdminActionRequest;
import com.kursbul.api.dto.admin.AdminReportDetail;
import com.kursbul.api.dto.admin.AdminReportItem;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import com.kursbul.api.service.admin.AdminReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The report queue of the platform admin (doc 21, doc 23). Admins only: every other account is 403, no token 401. */
@Tag(name = "Admin: reports", description = "Report queue, detail with context, resolve and dismiss")
@RestController
@RequestMapping(path = "/api/v1/admin/reports", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminReportController {

    private final AdminReportService reports;

    public AdminReportController(AdminReportService reports) {
        this.reports = reports;
    }

    @Operation(summary = "The queue: OPEN reports first, oldest first, then closed ones (filters status, targetType)")
    @GetMapping
    public PageResponse<AdminReportItem> list(@RequestParam(required = false) ReportStatus status,
                                              @RequestParam(required = false) ReportTargetType targetType,
                                              @RequestParam(defaultValue = "0") @Min(0) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return reports.list(status, targetType, page, size);
    }

    @Operation(summary = "One report with the context of its target (a message with 5 messages before and after). Logged")
    @GetMapping("/{reportId}")
    public AdminReportDetail get(@PathVariable UUID reportId) {
        return reports.get(reportId);
    }

    @Operation(summary = "Close an OPEN report as resolved (optional note, 500 characters). Does not act on the target; 409 REPORT_NOT_OPEN")
    @PostMapping("/{reportId}/resolve")
    public AdminReportItem resolve(@PathVariable UUID reportId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return reports.resolve(reportId, request == null ? null : request.note());
    }

    @Operation(summary = "Close an OPEN report as dismissed (optional note, 500 characters); 409 REPORT_NOT_OPEN")
    @PostMapping("/{reportId}/dismiss")
    public AdminReportItem dismiss(@PathVariable UUID reportId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return reports.dismiss(reportId, request == null ? null : request.note());
    }
}
