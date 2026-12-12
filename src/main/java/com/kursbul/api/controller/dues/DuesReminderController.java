package com.kursbul.api.controller.dues;

import com.kursbul.api.dto.dues.DuesReminderRequest;
import com.kursbul.api.dto.dues.DuesReminderResponse;
import com.kursbul.api.service.dues.DuesReminderService;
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
 * The monthly payment reminder of a course (doc 33 section 17). Same access as the dues routes: OWNER and STAFF of the provider, an admin gets 403 as
 * well. Reading is never gated; PUT and DELETE need the entitlement {@code DUES}.
 */
@Tag(name = "Dues (provider)", description = "Aidat takibi of a course: period list, record, bulk, multiple periods, correct, cancel (doc 33); the Excel export is in the exports tag")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses/{courseId}/dues/reminder", produces = MediaType.APPLICATION_JSON_VALUE)
public class DuesReminderController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final DuesReminderService reminders;

    public DuesReminderController(DuesReminderService reminders) {
        this.reminders = reminders;
    }

    @Operation(summary = "The payment reminder of the course: {enabled, startDay, endDay} (nulls when off). Never gated")
    @GetMapping
    @PreAuthorize(MEMBER)
    public DuesReminderResponse get(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        return reminders.get(providerId, courseId);
    }

    @Operation(summary = "Turn the monthly payment reminder on or change it: the payment period as days of the month (1 to 31, start not after end; a day past the month's last day means the last day). On the first day every active student without a record for the month gets a reminder, on the last day a second one. 400 DUES_REMINDER_MONTHLY_ONLY for a course that is not MONTHLY or is free. Needs DUES")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public DuesReminderResponse put(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody DuesReminderRequest request) {
        return reminders.put(providerId, courseId, request);
    }

    @Operation(summary = "Turn the payment reminder off (204, also when it was off). Needs DUES")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MEMBER)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID courseId) {
        reminders.delete(providerId, courseId);
    }
}
