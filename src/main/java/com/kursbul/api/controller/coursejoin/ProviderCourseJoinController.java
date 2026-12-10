package com.kursbul.api.controller.coursejoin;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursejoin.AcceptJoinRequest;
import com.kursbul.api.dto.coursejoin.PendingJoinCountResponse;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse;
import com.kursbul.api.dto.coursejoin.RejectJoinRequest;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.service.coursejoin.ProviderCourseJoinService;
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

/**
 * The pending joins of a provider, kurum side (doc 31). OWNER and STAFF of the provider only (an admin gets 403 too: data about children);
 * another provider's join under your own provider id is a 404. Accept and reject need the entitlement STUDENT_MANAGEMENT; the reads never do.
 */
@Tag(name = "Course joins (provider)", description = "Pending joins with the course code: list, count, accept (match or new student), reject (doc 31)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/course-joins", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderCourseJoinController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final ProviderCourseJoinService joins;

    public ProviderCourseJoinController(ProviderCourseJoinService joins) {
        this.joins = joins;
    }

    @Operation(summary = "The joins of the provider (filters courseId, status; newest first; page, size up to 100). PENDING rows carry suggestedMatches")
    @GetMapping
    @PreAuthorize(MEMBER)
    public PageResponse<ProviderCourseJoinResponse> list(@PathVariable UUID providerId,
                                                         @RequestParam(required = false) UUID courseId,
                                                         @RequestParam(required = false) CourseJoinStatus status,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return joins.list(providerId, courseId, status, page, size);
    }

    @Operation(summary = "The number of pending joins (the menu badge); optional courseId counts one course only (a foreign course is 404 COURSE_NOT_FOUND)")
    @GetMapping("/count")
    @PreAuthorize(MEMBER)
    public PendingJoinCountResponse count(@PathVariable UUID providerId, @RequestParam(required = false) UUID courseId) {
        return joins.count(providerId, courseId);
    }

    @Operation(summary = "One join with the suggested matches")
    @GetMapping("/{joinId}")
    @PreAuthorize(MEMBER)
    public ProviderCourseJoinResponse get(@PathVariable UUID providerId, @PathVariable UUID joinId) {
        return joins.get(providerId, joinId);
    }

    @Operation(summary = "Accept: with studentId match an existing student (not linked to another account), without it create a new one (source JOIN_CODE, appliedViaApp false); opens the enrolment (409 COURSE_FULL). Needs STUDENT_MANAGEMENT")
    @PostMapping("/{joinId}/accept")
    @PreAuthorize(MEMBER)
    public ProviderCourseJoinResponse accept(@PathVariable UUID providerId, @PathVariable UUID joinId,
                                             @Valid @RequestBody(required = false) AcceptJoinRequest request) {
        return joins.accept(providerId, joinId, request);
    }

    @Operation(summary = "Reject with an optional reason (up to 500 characters, shown to the user). Needs STUDENT_MANAGEMENT")
    @PostMapping("/{joinId}/reject")
    @PreAuthorize(MEMBER)
    public ProviderCourseJoinResponse reject(@PathVariable UUID providerId, @PathVariable UUID joinId,
                                             @Valid @RequestBody(required = false) RejectJoinRequest request) {
        return joins.reject(providerId, joinId, request);
    }
}
