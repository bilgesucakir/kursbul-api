package com.kursbul.api.controller.activitylog;

import com.kursbul.api.dto.activitylog.ActivityEntryResponse;
import com.kursbul.api.dto.activitylog.ActorKind;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.service.activitylog.ActivityHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A provider's activity history (doc 11, doc 22). OWNER and STAFF of the provider only (an admin gets 403; the admin view of
 * the whole log is a separate, later feature). Users see no log at all (doc 11), so there is no account-level history route.
 */
@Tag(name = "Activity history (provider)", description = "Who did what in the provider's own account")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/activity", produces = MediaType.APPLICATION_JSON_VALUE)
public class ActivityHistoryController {

    private final ActivityHistoryService history;

    public ActivityHistoryController(ActivityHistoryService history) {
        this.history = history;
    }

    @Operation(summary = "The provider's history, newest first (filters targetType, targetId, actorKind, from, to; size up to 100)")
    @GetMapping
    @PreAuthorize("@access.isProviderMember(#providerId)")
    public PageResponse<ActivityEntryResponse> list(@PathVariable UUID providerId,
                                                    @RequestParam(required = false) @Size(max = 50) String targetType,
                                                    @RequestParam(required = false) UUID targetId,
                                                    @RequestParam(required = false) ActorKind actorKind,
                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return history.history(providerId, targetType, targetId, actorKind, from, to, page, size);
    }
}
