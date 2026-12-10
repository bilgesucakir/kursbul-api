package com.kursbul.api.controller.dues;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.dues.DuesRecordResponse;
import com.kursbul.api.dto.dues.DuesStatusResponse;
import com.kursbul.api.dto.dues.DuesTotalsResponse;
import com.kursbul.api.service.dues.DuesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Provider-level reads of the aidat records (doc 33): a student's history across courses and the totals. OWNER and STAFF of the provider only; never gated. */
@Tag(name = "Dues (provider)", description = "Aidat takibi of a course: period list, record, bulk, multiple periods, correct, cancel (doc 33); the Excel export is in the exports tag")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class DuesProviderController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final DuesService dues;

    public DuesProviderController(DuesService dues) {
        this.dues = dues;
    }

    @Operation(summary = "The aidat records of one student across the courses of the provider (cancelled ones too), newest period first")
    @GetMapping("/students/{studentId}/dues")
    @PreAuthorize(MEMBER)
    public PageResponse<DuesRecordResponse> studentHistory(@PathVariable UUID providerId, @PathVariable UUID studentId,
                                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return dues.studentHistory(providerId, studentId, page, size);
    }

    @Operation(summary = "The paid-until view: the active students with an open enrolment today in the courses that have aidat, each with the latest recorded period (lastPaidPeriodStart, paidUntil, lastPaidOn), "
            + "the period of today and `overdue` = the period of today is not recorded (null for per-term and per-session courses). Optional courseId, overdueOnly=true; sorted by course and name; page, size up to 100. Never gated")
    @GetMapping("/dues/status")
    @PreAuthorize(MEMBER)
    public PageResponse<DuesStatusResponse> status(@PathVariable UUID providerId, @RequestParam(required = false) UUID courseId,
                                                   @RequestParam(defaultValue = "false") boolean overdueOnly,
                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return dues.status(providerId, courseId, overdueOnly, page, size);
    }

    @Operation(summary = "Count and sum of the RECORDED records paid between from and to (default: this year until today; at most 1830 days), per billing period and period start, cancelled records excluded, plus the same totals per course in `courses`. Optional courseId")
    @GetMapping("/dues/totals")
    @PreAuthorize(MEMBER)
    public DuesTotalsResponse totals(@PathVariable UUID providerId, @RequestParam(required = false) UUID courseId,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return dues.totals(providerId, courseId, from, to);
    }
}
