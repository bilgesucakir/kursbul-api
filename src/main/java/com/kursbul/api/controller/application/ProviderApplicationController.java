package com.kursbul.api.controller.application;

import com.kursbul.api.dto.application.ApplicationListSort;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ProviderApplicationSummaryResponse;
import com.kursbul.api.dto.application.RejectRequest;
import com.kursbul.api.dto.application.RemoveRequest;
import com.kursbul.api.dto.application.TryoutInviteRequest;
import com.kursbul.api.dto.application.VersionRequest;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.service.application.ProviderApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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
 * Applications to a provider's courses, the provider side (doc 19). OWNER and STAFF of the provider only: an admin gets
 * 403 as well (health data, children's data). Any other account gets 403 also for ids that do not exist (no id
 * probing); another provider's application or course under your own provider id is a 404.
 */
@Tag(name = "Applications (provider)", description = "The provider's inbox and the status changes")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderApplicationController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final ProviderApplicationService applications;

    public ProviderApplicationController(ProviderApplicationService applications) {
        this.applications = applications;
    }

    @Operation(summary = "The applications to all courses of the provider (filters courseId, status, unseen, q = part of the applicant's name, up to 100 characters; sort NEWEST (default) / OLDEST / NAME_ASC / NAME_DESC / STATUS, else 400; page, size up to 100)")
    @GetMapping("/applications")
    @PreAuthorize(MEMBER)
    public PageResponse<ProviderApplicationSummaryResponse> list(@PathVariable UUID providerId,
                                                         @RequestParam(required = false) UUID courseId,
                                                         @RequestParam(required = false) ApplicationStatus status,
                                                         @RequestParam(required = false) Boolean unseen,
                                                         @RequestParam(required = false) @Size(max = 100) String q,
                                                         @RequestParam(required = false) ApplicationListSort sort,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return applications.list(providerId, courseId, status, unseen, q, sort, page, size);
    }

    @Operation(summary = "The applications to one course (filters status, unseen, q; the same sort values)")
    @GetMapping("/courses/{courseId}/applications")
    @PreAuthorize(MEMBER)
    public PageResponse<ProviderApplicationSummaryResponse> listOfCourse(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                                                 @RequestParam(required = false) ApplicationStatus status,
                                                                 @RequestParam(required = false) Boolean unseen,
                                                                 @RequestParam(required = false) @Size(max = 100) String q,
                                                                 @RequestParam(required = false) ApplicationListSort sort,
                                                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return applications.list(providerId, courseId, status, unseen, q, sort, page, size);
    }

    @Operation(summary = "One application with the full form data (health data decrypted here)")
    @GetMapping("/applications/{applicationId}")
    @PreAuthorize(MEMBER)
    public ApplicationResponse get(@PathVariable UUID providerId, @PathVariable UUID applicationId) {
        return applications.get(providerId, applicationId);
    }

    @Operation(summary = "SUBMITTED to IN_REVIEW (needs the version)")
    @PostMapping(path = "/applications/{applicationId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public ApplicationResponse review(@PathVariable UUID providerId, @PathVariable UUID applicationId, @Valid @RequestBody VersionRequest request) {
        return applications.review(providerId, applicationId, request);
    }

    @Operation(summary = "Invite to the tryout: to TRYOUT_PENDING (only courses with tryouts; date and place required)")
    @PostMapping(path = "/applications/{applicationId}/tryout-invitation", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public ApplicationResponse inviteToTryout(@PathVariable UUID providerId, @PathVariable UUID applicationId,
                                              @Valid @RequestBody TryoutInviteRequest request) {
        return applications.inviteToTryout(providerId, applicationId, request);
    }

    @Operation(summary = "Accept (courses with tryouts: only from TRYOUT_PENDING)")
    @PostMapping(path = "/applications/{applicationId}/accept", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public ApplicationResponse accept(@PathVariable UUID providerId, @PathVariable UUID applicationId, @Valid @RequestBody VersionRequest request) {
        return applications.accept(providerId, applicationId, request);
    }

    @Operation(summary = "Reject (any status before acceptance; the reason and the note are optional)")
    @PostMapping(path = "/applications/{applicationId}/reject", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public ApplicationResponse reject(@PathVariable UUID providerId, @PathVariable UUID applicationId, @Valid @RequestBody RejectRequest request) {
        return applications.reject(providerId, applicationId, request);
    }

    @Operation(summary = "Remove an accepted student from the course (ACCEPTED to REMOVED; the note is optional)")
    @PostMapping(path = "/applications/{applicationId}/remove", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public ApplicationResponse remove(@PathVariable UUID providerId, @PathVariable UUID applicationId, @Valid @RequestBody RemoveRequest request) {
        return applications.remove(providerId, applicationId, request);
    }
}
