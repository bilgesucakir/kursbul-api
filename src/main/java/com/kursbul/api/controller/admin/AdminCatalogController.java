package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.admin.AdminCourseDetail;
import com.kursbul.api.dto.admin.AdminCourseItem;
import com.kursbul.api.dto.admin.AdminImageItem;
import com.kursbul.api.dto.admin.AdminMembershipItem;
import com.kursbul.api.dto.admin.AdminProviderItem;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.service.admin.AdminCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The admin panel's provider, course, picture and membership lists and the course view (doc 23 section 8). Admins only. */
@Tag(name = "Admin: catalog", description = "Provider, course, picture and membership lists and the course view")
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminCatalogController {

    private final AdminCatalogService catalog;

    public AdminCatalogController(AdminCatalogService catalog) {
        this.catalog = catalog;
    }

    @Operation(summary = "Providers, newest first, inactive and hidden ones too, no contact data (filters q = part of the name, active, visible, type)")
    @GetMapping("/providers")
    public PageResponse<AdminProviderItem> providers(@RequestParam(required = false) @Size(max = 100) String q,
                                                     @RequestParam(required = false) Boolean active,
                                                     @RequestParam(required = false) Boolean visible,
                                                     @RequestParam(required = false) ProviderType type,
                                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.providers(q, active, visible, type, page, size);
    }

    @Operation(summary = "Courses of every status, most recently changed first (filters q = part of the name, status, type, providerId, onHold)")
    @GetMapping("/courses")
    public PageResponse<AdminCourseItem> courses(@RequestParam(required = false) @Size(max = 100) String q,
                                                 @RequestParam(required = false) CourseStatus status,
                                                 @RequestParam(required = false) CourseType type,
                                                 @RequestParam(required = false) UUID providerId,
                                                 @RequestParam(required = false) Boolean onHold,
                                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.courses(q, status, type, providerId, onHold, page, size);
    }

    @Operation(summary = "One course as its provider sees it (every field, the admin hold and its note) plus the provider and counts. 404 COURSE_NOT_FOUND")
    @GetMapping("/courses/{courseId}")
    public AdminCourseDetail course(@PathVariable UUID courseId) {
        return catalog.course(courseId);
    }

    @Operation(summary = "Pictures, newest first, with their public addresses (filters kind, providerId)")
    @GetMapping("/images")
    public PageResponse<AdminImageItem> images(@RequestParam(required = false) ImageKind kind,
                                               @RequestParam(required = false) UUID providerId,
                                               @RequestParam(defaultValue = "0") @Min(0) int page,
                                               @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.images(kind, providerId, page, size);
    }

    @Operation(summary = "The membership of every provider (filters state, plan = STARTER or PRO, freeTrial = in the plan's free month, source). No payer")
    @GetMapping("/memberships")
    public PageResponse<AdminMembershipItem> memberships(@RequestParam(required = false) MembershipState state,
                                                         @RequestParam(required = false) @Pattern(regexp = "^(STARTER|PRO)$") String plan,
                                                         @RequestParam(required = false) Boolean freeTrial,
                                                         @RequestParam(required = false) MembershipSource source,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.memberships(state, plan, freeTrial, source, page, size);
    }
}
