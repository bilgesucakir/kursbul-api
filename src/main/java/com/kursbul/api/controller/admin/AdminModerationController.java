package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminActionRequest;
import com.kursbul.api.dto.admin.AdminCourseResponse;
import com.kursbul.api.dto.admin.AdminImageResponse;
import com.kursbul.api.dto.admin.AdminMessageResponse;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.service.admin.AdminModerationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Moderation actions of the platform admin (doc 23): provider switch, account suspension, course takedown, message removal, picture removal. Admins only. */
@Tag(name = "Admin: moderation", description = "Deactivate a provider, suspend an account, unpublish a course, remove a message or a picture")
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminModerationController {

    private final AdminModerationService moderation;

    public AdminModerationController(AdminModerationService moderation) {
        this.moderation = moderation;
    }

    @Operation(summary = "Hide a provider and its courses from the public; chat sending stops (409 PROVIDER_ALREADY_INACTIVE). Optional note")
    @PostMapping("/providers/{providerId}/deactivate")
    public AdminProviderResponse deactivateProvider(@PathVariable UUID providerId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.deactivateProvider(providerId, note(request));
    }

    @Operation(summary = "Switch a provider back on (409 PROVIDER_ALREADY_ACTIVE). Optional note")
    @PostMapping("/providers/{providerId}/activate")
    public AdminProviderResponse activateProvider(@PathVariable UUID providerId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.activateProvider(providerId, note(request));
    }

    @Operation(summary = "Suspend an account: logged out everywhere, login refused. Not for admins (409 ADMIN_ACCOUNT_PROTECTED, also oneself)")
    @PostMapping("/accounts/{accountId}/suspend")
    public AdminAccountResponse suspendAccount(@PathVariable UUID accountId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.suspendAccount(accountId, note(request));
    }

    @Operation(summary = "Lift a suspension (409 ACCOUNT_NOT_SUSPENDED when the account is active)")
    @PostMapping("/accounts/{accountId}/reactivate")
    public AdminAccountResponse reactivateAccount(@PathVariable UUID accountId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.reactivateAccount(accountId, note(request));
    }

    @Operation(summary = "Take a published course down (back to DRAFT) and put it on admin hold: the provider cannot publish it again (409 COURSE_ON_ADMIN_HOLD) until the hold is released; 409 INVALID_COURSE_STATE when it is not published")
    @PostMapping("/courses/{courseId}/unpublish")
    public AdminCourseResponse unpublishCourse(@PathVariable UUID courseId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.unpublishCourse(courseId, note(request));
    }

    @Operation(summary = "Release the admin hold of a course (409 COURSE_NOT_ON_HOLD). The course stays a draft; the provider publishes it again")
    @PostMapping("/courses/{courseId}/release-hold")
    public AdminCourseResponse releaseCourseHold(@PathVariable UUID courseId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.releaseCourseHold(courseId, note(request));
    }

    @Operation(summary = "Replace a chat message's body with the removal marker; the row stays (409 MESSAGE_ALREADY_REMOVED)")
    @PostMapping("/messages/{messageId}/remove")
    public AdminMessageResponse removeMessage(@PathVariable UUID messageId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.removeMessage(messageId, note(request));
    }

    @Operation(summary = "Remove a picture (logo, cover, course photo or venue photo): the row is deleted and its files are queued for deletion from the image storage. Optional note; 404 IMAGE_NOT_FOUND")
    @DeleteMapping("/images/{imageId}")
    public AdminImageResponse removeImage(@PathVariable UUID imageId, @Valid @RequestBody(required = false) AdminActionRequest request) {
        return moderation.removeImage(imageId, note(request));
    }

    private static String note(AdminActionRequest request) {
        return request == null ? null : request.note();
    }
}
