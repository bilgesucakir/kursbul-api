package com.kursbul.api.controller.application;

import com.kursbul.api.dto.application.ApplicationRequest;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ApplicationSummaryResponse;
import com.kursbul.api.dto.application.MyCourseResponse;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.service.application.ApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Applications of one account, the applicant side (doc 19). Self only, an admin gets 403 as well (children's data):
 * {@code @access.isSelf}. An application id of another account under your own account id is a 404.
 */
@Tag(name = "Applications (applicant)", description = "Apply, Başvurularım, withdraw, leave, Kurslarım")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountApplicationController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final ApplicationService applications;

    public AccountApplicationController(ApplicationService applications) {
        this.applications = applications;
    }

    @Operation(summary = "Apply to a course (201 the application; 404 COURSE_NOT_FOUND for a course that is not public)")
    @PostMapping(path = "/applications", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.CREATED)
    public ApplicationResponse submit(@PathVariable UUID accountId, @Valid @RequestBody ApplicationRequest request) {
        return applications.submit(accountId, request);
    }

    @Operation(summary = "Başvurularım: my applications (filter status; newest first; page, size up to 100)")
    @GetMapping("/applications")
    @PreAuthorize(SELF)
    public PageResponse<ApplicationSummaryResponse> list(@PathVariable UUID accountId,
                                                         @RequestParam(required = false) ApplicationStatus status,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return applications.list(accountId, status, page, size);
    }

    @Operation(summary = "One of my applications (tryout details only while TRYOUT_PENDING)")
    @GetMapping("/applications/{applicationId}")
    @PreAuthorize(SELF)
    public ApplicationResponse get(@PathVariable UUID accountId, @PathVariable UUID applicationId) {
        return applications.get(accountId, applicationId);
    }

    @Operation(summary = "Withdraw (only from SUBMITTED, IN_REVIEW, TRYOUT_PENDING)")
    @PostMapping("/applications/{applicationId}/withdraw")
    @PreAuthorize(SELF)
    public ApplicationResponse withdraw(@PathVariable UUID accountId, @PathVariable UUID applicationId) {
        return applications.withdraw(accountId, applicationId);
    }

    @Operation(summary = "Leave the course (only from ACCEPTED)")
    @PostMapping("/applications/{applicationId}/leave")
    @PreAuthorize(SELF)
    public ApplicationResponse leave(@PathVariable UUID accountId, @PathVariable UUID applicationId) {
        return applications.leave(accountId, applicationId);
    }

    @Operation(summary = "Withdraw the health data consent of an application (204; deletes the health data, the application stays; 404 HEALTH_CONSENT_NOT_FOUND when there is none)")
    @DeleteMapping("/applications/{applicationId}/health-consent")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdrawHealthConsent(@PathVariable UUID accountId, @PathVariable UUID applicationId) {
        applications.withdrawHealthConsent(accountId, applicationId);
    }

    @Operation(summary = "Kurslarım: my courses (accepted applications and open enrolments of students linked to the account; source APPLICATION or ENROLMENT; newest first)")
    @GetMapping("/courses")
    @PreAuthorize(SELF)
    public PageResponse<MyCourseResponse> myCourses(@PathVariable UUID accountId,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return applications.myCourses(accountId, page, size);
    }
}
