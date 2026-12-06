package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.admin.AdminAccountItem;
import com.kursbul.api.dto.admin.AdminApplicationDetail;
import com.kursbul.api.dto.admin.AdminApplicationItem;
import com.kursbul.api.dto.admin.AdminBranchTree;
import com.kursbul.api.dto.admin.AdminCustomBranch;
import com.kursbul.api.dto.admin.AdminOverview;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.admin.AdminDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The admin panel's lists and counts (doc 23 section 7): overview, accounts, applications, branches. Admins only. */
@Tag(name = "Admin: lists", description = "Overview counts, account list, applications without health data, branch counts and the Diğer names")
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminDirectoryController {

    private static final Set<String> ACCOUNT_PARAMS = Set.of("type", "status", "q", "page", "size");

    private final AdminDirectoryService directory;

    public AdminDirectoryController(AdminDirectoryService directory) {
        this.directory = directory;
    }

    @Operation(summary = "Counts at a glance: accounts by type and status, providers, courses by status and on hold, applications of the last 30 days, open reports")
    @GetMapping("/overview")
    public AdminOverview overview() {
        return directory.overview();
    }

    @Operation(summary = "Accounts, newest first, without email or phone (filters type, status, q = part of the name). Each page is logged")
    @GetMapping("/accounts")
    public PageResponse<AdminAccountItem> accounts(@RequestParam(required = false) AccountType type,
                                                   @RequestParam(required = false) AccountStatus status,
                                                   @RequestParam(required = false) @Size(max = 100) String q,
                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                                   @RequestParam Map<String, String> all) {
        // The list never takes contact data: an email or phone in the URL (or any other unknown parameter) is refused, not ignored.
        if (!ACCOUNT_PARAMS.containsAll(all.keySet())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Unknown query parameter.");
        }
        return directory.accounts(type, status, q, page, size);
    }

    @Operation(summary = "Applications, newest first, without contact or health data (filters status, courseId, providerId, type, from, to). Each page is logged")
    @GetMapping("/applications")
    public PageResponse<AdminApplicationItem> applications(@RequestParam(required = false) ApplicationStatus status,
                                                           @RequestParam(required = false) UUID courseId,
                                                           @RequestParam(required = false) UUID providerId,
                                                           @RequestParam(required = false) CourseType type,
                                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return directory.applications(status, courseId, providerId, type, from, to, page, size);
    }

    @Operation(summary = "One application: every answer except the health data (A6). Logged. 404 APPLICATION_NOT_FOUND")
    @GetMapping("/applications/{applicationId}")
    public AdminApplicationDetail application(@PathVariable UUID applicationId) {
        return directory.application(applicationId);
    }

    @Operation(summary = "Every course type with its categories, branches and sub-branches (inactive ones too) and how many courses use each")
    @GetMapping("/branches")
    public AdminBranchTree branches() {
        return directory.branches();
    }

    @Operation(summary = "The branch names providers typed as Diğer, grouped, most used first (filter type)")
    @GetMapping("/custom-branches")
    public PageResponse<AdminCustomBranch> customBranches(@RequestParam(required = false) CourseType type,
                                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                                          @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return directory.customBranches(type, page, size);
    }
}
