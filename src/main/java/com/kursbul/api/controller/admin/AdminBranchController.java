package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.admin.AdminPromoteBranchRequest;
import com.kursbul.api.dto.admin.AdminPromoteBranchResponse;
import com.kursbul.api.service.admin.AdminBranchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Adds a "Diğer" name to the fixed branch list (doc 23 section 11). Admins only. */
@Tag(name = "Admin: branches", description = "Turn a Diğer name into a branch or sub-branch and move its courses")
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminBranchController {

    private final AdminBranchService branches;

    public AdminBranchController(AdminBranchService branches) {
        this.branches = branches;
    }

    @Operation(summary = "Create a branch or sub-branch from a Diğer name (or map it onto targetBranchId) and move the matching courses of that type. "
            + "404 CUSTOM_BRANCH_NOT_FOUND, BRANCH_CATEGORY_NOT_FOUND, BRANCH_NOT_FOUND; 400 CATEGORY_TYPE_MISMATCH, BRANCH_TYPE_MISMATCH, INVALID_SLUG; "
            + "409 BRANCH_SLUG_EXISTS, BRANCH_EXISTS. Logged (ADMIN_BRANCH_ADDED)")
    @PostMapping(path = "/custom-branches/promote", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminPromoteBranchResponse promote(@Valid @RequestBody AdminPromoteBranchRequest request) {
        return branches.promote(request);
    }
}
