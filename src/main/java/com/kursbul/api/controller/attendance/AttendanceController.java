package com.kursbul.api.controller.attendance;

import com.kursbul.api.dto.attendance.AttendanceCounts;
import com.kursbul.api.dto.attendance.AttendanceCreateRequest;
import com.kursbul.api.dto.attendance.AttendanceResponse;
import com.kursbul.api.dto.attendance.AttendanceSummaryResponse;
import com.kursbul.api.dto.attendance.AttendanceUpdateRequest;
import com.kursbul.api.dto.attendance.RosterResponse;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.service.attendance.AttendanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * The yoklamas (attendance) of a course (doc 32). OWNER and STAFF of the provider only: an admin gets 403 as well (data about children), and any
 * other account gets 403 also for ids that do not exist. Another provider's course (or a session of another course) under your own ids is a 404.
 * The writes need the entitlement {@code ATTENDANCE}; the reads stay open after a downgrade.
 */
@Tag(name = "Attendance (provider)", description = "Yoklama of a course: roster, create, list, correct, delete (doc 32); the Excel export is in the exports tag")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses/{courseId}/attendance", produces = MediaType.APPLICATION_JSON_VALUE)
public class AttendanceController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final AttendanceService attendance;

    public AttendanceController(AttendanceService attendance) {
        this.attendance = attendance;
    }

    @Operation(summary = "The students to tick for a date and time: those with an enrolment open on the Turkish day of `at` (ISO instant, default now), sorted by name, with passive = the student is PASSIVE now")
    @GetMapping("/roster")
    @PreAuthorize(MEMBER)
    public RosterResponse roster(@PathVariable UUID providerId, @PathVariable UUID courseId, @RequestParam(required = false) Instant at) {
        return attendance.roster(providerId, courseId, at);
    }

    @Operation(summary = "Create a yoklama (heldAt kept to the second, at most one day ahead; unique per course and heldAt, else 409 ATTENDANCE_ALREADY_EXISTS). Listed students must be enrolled that day (400 STUDENT_NOT_ENROLLED); roster students that are left out are saved absent. Needs ATTENDANCE")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public AttendanceResponse create(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody AttendanceCreateRequest request) {
        return attendance.create(providerId, courseId, request);
    }

    @Operation(summary = "The yoklamas of the course, newest first, with the present and absent counts (optional from / to = Turkish calendar days, both included; "
            + "optional studentId = only the yoklamas that hold a mark of that student, with studentPresent filled; 404 STUDENT_NOT_FOUND for another kurum's student; page, size up to 100)")
    @GetMapping
    @PreAuthorize(MEMBER)
    public PageResponse<AttendanceSummaryResponse> list(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                                        @RequestParam(required = false) UUID studentId,
                                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return attendance.list(providerId, courseId, studentId, from, to, page, size);
    }

    @Operation(summary = "Counts of the course in a range (from / to = Turkish calendar days, both included, both optional): sessionCount, presentCount, absentCount. "
            + "Optional studentId = that student's marks only (404 STUDENT_NOT_FOUND for another kurum's student). Never gated")
    @GetMapping("/summary")
    @PreAuthorize(MEMBER)
    public AttendanceCounts summary(@PathVariable UUID providerId, @PathVariable UUID courseId, @RequestParam(required = false) UUID studentId,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return attendance.summary(providerId, courseId, studentId, from, to);
    }

    @Operation(summary = "One yoklama with its entries (student, present, note), sorted by name, and the version")
    @GetMapping("/{sessionId}")
    @PreAuthorize(MEMBER)
    public AttendanceResponse get(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID sessionId) {
        return attendance.get(providerId, courseId, sessionId);
    }

    @Operation(summary = "Correct a yoklama (needs the version; heldAt and the entries are replaced, roster students that are left out are absent). Needs ATTENDANCE")
    @PutMapping(path = "/{sessionId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public AttendanceResponse update(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID sessionId,
                                     @Valid @RequestBody AttendanceUpdateRequest request) {
        return attendance.update(providerId, courseId, sessionId, request);
    }

    @Operation(summary = "Delete a yoklama with its entries. Needs ATTENDANCE")
    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MEMBER)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID sessionId) {
        attendance.delete(providerId, courseId, sessionId);
    }
}
