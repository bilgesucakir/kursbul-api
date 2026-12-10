package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminActionRequest;
import com.kursbul.api.dto.admin.AdminDeletionResponse;
import com.kursbul.api.dto.admin.AdminEditRequest;
import com.kursbul.api.dto.admin.AdminPlanRequest;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.dto.admin.AdminTransitStopsRequest;
import com.kursbul.api.dto.location.TransitStopResponse;
import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.dto.location.LocationResponse;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.service.admin.AdminDeletionService;
import com.kursbul.api.service.admin.AdminEditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin edits (A7), deletions (A2) and the hand plan switch (A3), doc 23 section 6. Admins only. Every call is logged in the same
 * transaction; the note of an edit or a plan switch is required, the note of a deletion optional. Notes hold no personal data.
 */
@Tag(name = "Admin: edit and delete", description = "Edit accounts, providers, locations and courses; delete accounts, providers and courses; switch a plan")
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminManageController {

    private final AdminEditService edits;
    private final AdminDeletionService deletions;

    public AdminManageController(AdminEditService edits, AdminDeletionService deletions) {
        this.edits = edits;
        this.deletions = deletions;
    }

    // ---------------------------------------------------------------- edits (A7)

    @Operation(summary = "Edit an account's name, phone, home place or language (never the email; not admins: 409 ADMIN_ACCOUNT_PROTECTED). Note required")
    @PatchMapping(path = "/accounts/{accountId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminAccountResponse editAccount(@PathVariable UUID accountId, @Valid @RequestBody AdminEditRequest request) {
        return edits.editAccount(accountId, request);
    }

    @Operation(summary = "Edit a provider's page with the owner's rules (version required, 409 on a stale one). Note required; the team sees it")
    @PatchMapping(path = "/providers/{providerId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProviderResponse editProvider(@PathVariable UUID providerId, @Valid @RequestBody AdminEditRequest request) {
        return edits.editProvider(providerId, request);
    }

    @Operation(summary = "Edit a location of the provider with the owner's rules (version required). Note required; the team sees it")
    @PatchMapping(path = "/providers/{providerId}/locations/{locationId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LocationResponse editLocation(@PathVariable UUID providerId, @PathVariable UUID locationId, @Valid @RequestBody AdminEditRequest request) {
        return edits.editLocation(providerId, locationId, request);
    }

    @Operation(summary = "Replace all transit stops of a location with the owner's rules per stop (at most 30; an empty list clears them). Note required; the team sees it")
    @PutMapping(path = "/providers/{providerId}/locations/{locationId}/transit-stops", consumes = MediaType.APPLICATION_JSON_VALUE)
    public List<TransitStopResponse> replaceTransitStops(@PathVariable UUID providerId, @PathVariable UUID locationId,
                                                         @Valid @RequestBody AdminTransitStopsRequest request) {
        return edits.replaceTransitStops(providerId, locationId, request);
    }

    @Operation(summary = "Edit a course with the provider's rules (version required). Note required; the team sees it")
    @PatchMapping(path = "/courses/{courseId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CourseResponse editCourse(@PathVariable UUID courseId, @Valid @RequestBody AdminEditRequest request) {
        return edits.editCourse(courseId, request);
    }

    // ---------------------------------------------------------------- plan (A3)

    @Operation(summary = "Switch the running membership between STARTER and PRO to fix a problem. Note required. 409 NO_RUNNING_MEMBERSHIP, PLAN_ALREADY_SET")
    @PostMapping(path = "/providers/{providerId}/membership/plan", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminProviderResponse switchPlan(@PathVariable UUID providerId, @Valid @RequestBody AdminPlanRequest request) {
        return edits.switchPlan(providerId, request);
    }

    // ---------------------------------------------------------------- deletions (A2)

    @Operation(summary = "Delete an account as the person's own deletion does (not admins; 409 SOLE_PROVIDER_OWNER). Optional note. Cannot be undone")
    @DeleteMapping("/accounts/{accountId}")
    public AdminDeletionResponse deleteAccount(@PathVariable UUID accountId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return deletions.deleteAccount(accountId, note(request));
    }

    @Operation(summary = "Delete a provider as the owner's own deletion does (courses, locations, applications, pictures, threads). Optional note. Cannot be undone")
    @DeleteMapping("/providers/{providerId}")
    public AdminDeletionResponse deleteProvider(@PathVariable UUID providerId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return deletions.deleteProvider(providerId, note(request));
    }

    @Operation(summary = "Delete a course as the provider's own deletion does (409 COURSE_HAS_APPLICATIONS). Optional note; the team sees it")
    @DeleteMapping("/courses/{courseId}")
    public AdminDeletionResponse deleteCourse(@PathVariable UUID courseId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return deletions.deleteCourse(courseId, note(request));
    }

    private static String note(AdminActionRequest request) {
        return request == null ? null : request.note();
    }
}
