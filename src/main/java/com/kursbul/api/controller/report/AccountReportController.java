package com.kursbul.api.controller.report;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.report.CreateReportRequest;
import com.kursbul.api.dto.report.ReportResponse;
import com.kursbul.api.service.report.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reports (doc 21). Any verified account reports as itself, self only (an admin gets 403 as well); provider managers
 * use this same route. Handling reports is the admin's job in step 9.
 */
@Tag(name = "Reports", description = "Report a message, a course or a provider")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/reports", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountReportController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final ReportService reports;

    public AccountReportController(ReportService reports) {
        this.reports = reports;
    }

    @Operation(summary = "Report a MESSAGE (of a thread I am part of), a public COURSE, a public PROVIDER or a public IMAGE (a photo or logo the public can see). One open report per target; 409 ALREADY_REPORTED")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.CREATED)
    public ReportResponse create(@PathVariable UUID accountId, @Valid @RequestBody CreateReportRequest request) {
        return reports.create(accountId, request);
    }

    @Operation(summary = "My reports, newest first (id, targetType, status, createdAt)")
    @GetMapping
    @PreAuthorize(SELF)
    public PageResponse<ReportResponse> list(@PathVariable UUID accountId,
                                             @RequestParam(defaultValue = "0") @Min(0) int page,
                                             @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return reports.list(accountId, page, size);
    }
}
