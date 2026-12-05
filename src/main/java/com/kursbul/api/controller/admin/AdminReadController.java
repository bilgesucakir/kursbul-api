package com.kursbul.api.controller.admin;

import com.kursbul.api.dto.activitylog.ActorKind;
import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminActivityEntry;
import com.kursbul.api.dto.admin.AdminLookupRequest;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.service.admin.AdminReadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read views for support and security (doc 11, doc 23): the whole activity log, one account, one provider. Admins only. */
@Tag(name = "Admin: read views", description = "Activity log, account lookup by exact email, account and provider views")
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminReadController {

    private final AdminReadService read;

    public AdminReadController(AdminReadService read) {
        this.read = read;
    }

    @Operation(summary = "The whole activity log, newest first (filters providerId, actorAccountId, subjectAccountId, targetType, targetId, action, actorKind, from, to)")
    @GetMapping("/activity")
    public PageResponse<AdminActivityEntry> activity(@RequestParam(required = false) UUID providerId,
                                                     @RequestParam(required = false) UUID actorAccountId,
                                                     @RequestParam(required = false) UUID subjectAccountId,
                                                     @RequestParam(required = false) @Size(max = 50) String targetType,
                                                     @RequestParam(required = false) UUID targetId,
                                                     @RequestParam(required = false) @Size(max = 100) String action,
                                                     @RequestParam(required = false) ActorKind actorKind,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return read.activity(providerId, actorAccountId, subjectAccountId, targetType, targetId, action, actorKind, from, to, page, size);
    }

    @Operation(summary = "Find one account by its exact email (body, not URL; no listing, no partial match). Logged. 404 ACCOUNT_NOT_FOUND")
    @PostMapping(path = "/accounts/lookup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminAccountResponse lookup(@Valid @RequestBody AdminLookupRequest request) {
        return read.lookupByEmail(request.email());
    }

    @Operation(summary = "One account: the account fields with its status, and the provider it manages. Logged")
    @GetMapping("/accounts/{accountId}")
    public AdminAccountResponse account(@PathVariable UUID accountId) {
        return read.account(accountId);
    }

    @Operation(summary = "One provider: the active switch, public visibility and its managers with names. Logged")
    @GetMapping("/providers/{providerId}")
    public AdminProviderResponse provider(@PathVariable UUID providerId) {
        return read.provider(providerId);
    }
}
