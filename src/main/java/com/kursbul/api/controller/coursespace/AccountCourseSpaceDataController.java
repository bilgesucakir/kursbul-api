package com.kursbul.api.controller.coursespace;

import com.kursbul.api.dto.attendance.MemberAttendanceResponse;
import com.kursbul.api.dto.dues.MemberDuesResponse;
import com.kursbul.api.service.attendance.MemberAttendanceService;
import com.kursbul.api.service.dues.MemberDuesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The course space, the member side, part 2 (doc 20): the yoklama and the aidat of the students linked to the account. Read only, self only (an admin
 * gets 403 as well). A course the account is not a member of answers 404 COURSE_NOT_FOUND, exactly like a course that does not exist.
 */
@Tag(name = "Course space (member)", description = "Announcements, events, yoklama and aidat of the courses I am in")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/courses/{courseId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountCourseSpaceDataController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final MemberAttendanceService attendance;
    private final MemberDuesService dues;

    public AccountCourseSpaceDataController(MemberAttendanceService attendance, MemberDuesService dues) {
        this.attendance = attendance;
        this.dues = dues;
    }

    @Operation(summary = "My yoklama in a course: per student linked to my account, `summary` {sessionCount, presentCount, absentCount} and the newest `sessions` first "
            + "{sessionId, heldAt, heldDate, heldTime, present}; `size` (default 50, up to 200) caps the sessions per student")
    @GetMapping("/attendance")
    @PreAuthorize(SELF)
    public MemberAttendanceResponse attendance(@PathVariable UUID accountId, @PathVariable UUID courseId,
                                               @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return attendance.attendance(accountId, courseId, size);
    }

    @Operation(summary = "My aidat in a course: the payment setting (billingPeriod, priceAmount, reminder days) and per student linked to my account the recorded "
            + "`payments` (past payments) and the unpaid periods `due` (still to pay)")
    @GetMapping("/dues")
    @PreAuthorize(SELF)
    public MemberDuesResponse dues(@PathVariable UUID accountId, @PathVariable UUID courseId) {
        return dues.dues(accountId, courseId);
    }
}
