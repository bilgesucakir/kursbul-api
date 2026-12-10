package com.kursbul.api.controller.attendance;

import com.kursbul.api.dto.attendance.StudentAttendancePage;
import com.kursbul.api.service.attendance.AttendanceService;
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

/**
 * The attendance of one student across the courses of the kurum (doc 32). OWNER and STAFF of the provider only (an admin gets 403 too); a student of
 * another kurum is a 404 {@code STUDENT_NOT_FOUND}, a course of another kurum a 404 {@code COURSE_NOT_FOUND}. A read: never gated.
 */
@Tag(name = "Attendance (provider)", description = "Yoklama of a course: roster, create, list, correct, delete (doc 32); the Excel export is in the exports tag")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/students/{studentId}/attendance", produces = MediaType.APPLICATION_JSON_VALUE)
public class AttendanceStudentController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final AttendanceService attendance;

    public AttendanceStudentController(AttendanceService attendance) {
        this.attendance = attendance;
    }

    @Operation(summary = "The marks of one student in the yoklamas of the kurum's courses, newest first: sessionId, courseId, courseName, heldAt / heldDate / heldTime, present, note. "
            + "Optional courseId, from / to (Turkish calendar days, both included); page, size up to 100. `summary` {sessionCount, presentCount, absentCount} counts all matching marks, not only this page")
    @GetMapping
    @PreAuthorize(MEMBER)
    public StudentAttendancePage list(@PathVariable UUID providerId, @PathVariable UUID studentId, @RequestParam(required = false) UUID courseId,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(defaultValue = "0") @Min(0) int page,
                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return attendance.studentAttendance(providerId, studentId, courseId, from, to, page, size);
    }
}
