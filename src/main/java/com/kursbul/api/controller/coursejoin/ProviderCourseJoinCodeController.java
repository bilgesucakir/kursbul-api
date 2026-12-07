package com.kursbul.api.controller.coursejoin;

import com.kursbul.api.dto.coursejoin.JoinCodeRequest;
import com.kursbul.api.dto.coursejoin.JoinCodeResponse;
import com.kursbul.api.service.coursejoin.CourseJoinCodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The join code of a course, kurum side (doc 31). OWNER and STAFF of the provider only; any other account (an admin too) gets 403, also for
 * ids that do not exist. Another provider's course under your own provider id is a 404. The writes need the entitlement STUDENT_MANAGEMENT.
 */
@Tag(name = "Course join codes (provider)", description = "The one join code of a course: show, create or change the end date and switch, renew (doc 31)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses/{courseId}/join-code", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderCourseJoinCodeController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final CourseJoinCodeService codes;

    public ProviderCourseJoinCodeController(CourseJoinCodeService codes) {
        this.codes = codes;
    }

    @Operation(summary = "The join code of the course (404 JOIN_CODE_NOT_FOUND when there is none or the course is archived)")
    @GetMapping
    @PreAuthorize(MEMBER)
    public JoinCodeResponse get(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return codes.get(providerId, courseId);
    }

    @Operation(summary = "Create the code or change its end date (required, in the future, at most 180 days ahead) and switch. Needs STUDENT_MANAGEMENT")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public JoinCodeResponse put(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody JoinCodeRequest request) {
        return codes.put(providerId, courseId, request);
    }

    @Operation(summary = "A new random code; the old one stops working at once. Needs STUDENT_MANAGEMENT")
    @PostMapping("/renew")
    @PreAuthorize(MEMBER)
    public JoinCodeResponse renew(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return codes.renew(providerId, courseId);
    }
}
