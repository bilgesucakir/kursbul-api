package com.kursbul.api.controller.dues;

import com.kursbul.api.dto.dues.DuesBulkRequest;
import com.kursbul.api.dto.dues.DuesBulkResponse;
import com.kursbul.api.dto.dues.DuesCancelRequest;
import com.kursbul.api.dto.dues.DuesCorrectRequest;
import com.kursbul.api.dto.dues.DuesCourseResponse;
import com.kursbul.api.dto.dues.DuesMultiPeriodRequest;
import com.kursbul.api.dto.dues.DuesRecordRequest;
import com.kursbul.api.dto.dues.DuesRecordResponse;
import com.kursbul.api.dto.dues.DuesStudentsResponse;
import com.kursbul.api.service.dues.DuesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The aidat records of a course (doc 33). OWNER and STAFF of the provider only: an admin gets 403 as well (data about children), and any other
 * account gets 403 also for ids that do not exist. Another provider's course or record under your own ids is a 404. The writes need the entitlement
 * {@code DUES}; the reads stay open after a downgrade. Kursbul only records: no payment, no receipt.
 */
@Tag(name = "Dues (provider)", description = "Aidat takibi of a course: period list, record, bulk, multiple periods, correct, cancel (doc 33); the Excel export is in the exports tag")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses/{courseId}/dues", produces = MediaType.APPLICATION_JSON_VALUE)
public class DuesController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final DuesService dues;

    public DuesController(DuesService dues) {
        this.dues = dues;
    }

    @Operation(summary = "The records of one period of the course and the students that are not recorded for it. `period` is a date of the period (month, year, term start or lesson date; default today; ignored for a one-time course); `periodEnd` is the last day of a term: then every record whose term shares a day with it. A course that became free still lists its old records (courseFree true, no notRecorded; `period` then picks the records whose own period holds it, no `period` = all records); only new records are refused (400 DUES_COURSE_FREE)")
    @GetMapping
    @PreAuthorize(MEMBER)
    public DuesCourseResponse list(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate period,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd) {
        return dues.list(providerId, courseId, period, periodEnd);
    }

    @Operation(summary = "The students of the course, each with their own periods and which are paid (the payment entry screen): MONTHLY and YEARLY from the first aidat period (at most 24 months back) to 11 months ahead; PER_TERM and PER_SESSION the date `period` (default today; a term up to `periodEnd`) plus the recorded ones, for PER_SESSION also the past lessons without a payment; ONE_TIME a single period. A free course answers courseFree true and no students. Never gated")
    @GetMapping("/students")
    @PreAuthorize(MEMBER)
    public DuesStudentsResponse students(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate period,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd) {
        return dues.students(providerId, courseId, period, periodEnd);
    }

    @Operation(summary = "Record one period of one student (\"Ödendi\"). Amount default = the pre-fill (personal amount, else the regular price, never the İndirim); another amount sets differentAmountEntered. 409 DUES_ALREADY_RECORDED for a period that is recorded. Needs DUES")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public DuesRecordResponse record(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody DuesRecordRequest request) {
        return dues.record(providerId, courseId, request);
    }

    @Operation(summary = "\"Seçilenler ödedi\": the same period for up to 200 students, each with its own pre-fill. Students that are already recorded are skipped and listed in skipped[] with reason ALREADY_RECORDED (the only reason); a student that is not enrolled for the period is a 400 and nothing is saved. Needs DUES")
    @PostMapping(path = "/bulk", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public DuesBulkResponse bulk(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody DuesBulkRequest request) {
        return dues.bulk(providerId, courseId, request);
    }

    @Operation(summary = "\"Birden fazla dönemi ödendi say\": up to 36 periods of one student, each its own record, with a shared paid-on date and note. Optional periodEnds (the last days of the terms) and periodLabels (same length and order as periods, entries may be null) name the terms of a PER_TERM course. All or nothing (409 DUES_ALREADY_RECORDED). Needs DUES")
    @PostMapping(path = "/multi-period", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public List<DuesRecordResponse> multiPeriod(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody DuesMultiPeriodRequest request) {
        return dues.multiPeriod(providerId, courseId, request);
    }

    @Operation(summary = "One record with its version")
    @GetMapping("/{duesId}")
    @PreAuthorize(MEMBER)
    public DuesRecordResponse get(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID duesId) {
        return dues.get(providerId, courseId, duesId);
    }

    @Operation(summary = "Correct amount, paid-on date and note of a RECORDED record (needs the version; 409 STALE_VERSION, 409 DUES_CANCELLED). Every change is logged. Needs DUES")
    @PutMapping(path = "/{duesId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public DuesRecordResponse correct(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID duesId,
                                      @Valid @RequestBody DuesCorrectRequest request) {
        return dues.correct(providerId, courseId, duesId, request);
    }

    @Operation(summary = "Cancel a record with a required reason (needs the version). The record stays visible as CANCELLED, is not counted as paid, and the period can be recorded again. Needs DUES")
    @PostMapping(path = "/{duesId}/cancel", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public DuesRecordResponse cancel(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID duesId,
                                     @Valid @RequestBody DuesCancelRequest request) {
        return dues.cancel(providerId, courseId, duesId, request);
    }
}
