package com.kursbul.api.controller.coursespace;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.EventResponse;
import com.kursbul.api.service.coursespace.MemberSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The course space, the member side (doc 20): read only, apart from the read marks (opening an announcement or event, or
 * {@code POST .../read}). Self only (an admin gets 403 as well). A course the account is
 * not accepted in answers 404 COURSE_NOT_FOUND, exactly like a course that does not exist.
 */
@Tag(name = "Course space (member)", description = "Announcements and events of the courses I am accepted in")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountCourseSpaceController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final MemberSpaceService space;

    public AccountCourseSpaceController(MemberSpaceService space) {
        this.space = space;
    }

    @Operation(summary = "Announcements of a course I am accepted in: pinned first, then newest")
    @GetMapping("/courses/{courseId}/announcements")
    @PreAuthorize(SELF)
    public PageResponse<AnnouncementResponse> listAnnouncements(@PathVariable UUID accountId, @PathVariable UUID courseId,
                                                                @RequestParam(defaultValue = "0") @Min(0) int page,
                                                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return space.listAnnouncements(accountId, courseId, page, size);
    }

    @Operation(summary = "One announcement")
    @GetMapping("/courses/{courseId}/announcements/{announcementId}")
    @PreAuthorize(SELF)
    public AnnouncementResponse getAnnouncement(@PathVariable UUID accountId, @PathVariable UUID courseId, @PathVariable UUID announcementId) {
        return space.getAnnouncement(accountId, courseId, announcementId);
    }

    @Operation(summary = "Mark an announcement as read (once per account; for lists that show the whole text; 204 every time)")
    @PostMapping("/courses/{courseId}/announcements/{announcementId}/read")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAnnouncementRead(@PathVariable UUID accountId, @PathVariable UUID courseId, @PathVariable UUID announcementId) {
        space.markAnnouncementRead(accountId, courseId, announcementId);
    }

    @Operation(summary = "Events of a course I am accepted in: upcoming by default, past=true for the ones that are over")
    @GetMapping("/courses/{courseId}/events")
    @PreAuthorize(SELF)
    public PageResponse<EventResponse> listEvents(@PathVariable UUID accountId, @PathVariable UUID courseId,
                                                  @RequestParam(defaultValue = "false") boolean past,
                                                  @RequestParam(defaultValue = "0") @Min(0) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return space.listEvents(accountId, courseId, past, page, size);
    }

    @Operation(summary = "One event")
    @GetMapping("/courses/{courseId}/events/{eventId}")
    @PreAuthorize(SELF)
    public EventResponse getEvent(@PathVariable UUID accountId, @PathVariable UUID courseId, @PathVariable UUID eventId) {
        return space.getEvent(accountId, courseId, eventId);
    }

    @Operation(summary = "Mark an event as read (once per account; 204 every time)")
    @PostMapping("/courses/{courseId}/events/{eventId}/read")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markEventRead(@PathVariable UUID accountId, @PathVariable UUID courseId, @PathVariable UUID eventId) {
        space.markEventRead(accountId, courseId, eventId);
    }

    @Operation(summary = "Upcoming events of all my accepted courses, soonest first, with the course id and name (from = ISO time, default now)")
    @GetMapping("/events")
    @PreAuthorize(SELF)
    public PageResponse<EventResponse> upcomingEvents(@PathVariable UUID accountId,
                                                      @RequestParam(required = false) Instant from,
                                                      @RequestParam(defaultValue = "0") @Min(0) int page,
                                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return space.upcomingEvents(accountId, from, page, size);
    }
}
