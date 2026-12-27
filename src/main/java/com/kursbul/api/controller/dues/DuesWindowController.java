package com.kursbul.api.controller.dues;

import com.kursbul.api.dto.dues.DuesWindowRequest;
import com.kursbul.api.dto.dues.DuesWindowResponse;
import com.kursbul.api.service.dues.DuesWindowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The payment dates of a one-time course (doc 33 section 18): OWNER and STAFF of the provider. Reading is never gated, setting and removing need
 * {@code DUES}.
 */
@Tag(name = "Dues (provider)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses/{courseId}/dues/payment-window", produces = MediaType.APPLICATION_JSON_VALUE)
public class DuesWindowController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final DuesWindowService windows;

    public DuesWindowController(DuesWindowService windows) {
        this.windows = windows;
    }

    @Operation(summary = "The payment dates of a one-time course: {enabled, startDate, endDate} (nulls when none are set). Never gated")
    @GetMapping
    @PreAuthorize(MEMBER)
    public DuesWindowResponse get(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return windows.get(providerId, courseId);
    }

    @Operation(summary = "Set or change the days in which the one-time fee is expected (first and last day included). Until the first day nobody is listed as unpaid; after the last day an unpaid student is late and a payment is marked paidLate. 400 DUES_WINDOW_ONE_TIME_ONLY for a course that is not ONE_TIME or is free. Needs DUES")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public DuesWindowResponse put(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody DuesWindowRequest request) {
        return windows.put(providerId, courseId, request);
    }

    @Operation(summary = "Remove the payment dates (204, also when none were set). Needs DUES")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MEMBER)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        windows.delete(providerId, courseId);
    }
}
