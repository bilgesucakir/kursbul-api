package com.kursbul.api.controller.coursespace;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursespace.AnnouncementRequest;
import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.CourseMemberResponse;
import com.kursbul.api.dto.coursespace.EventRequest;
import com.kursbul.api.dto.coursespace.EventResponse;
import com.kursbul.api.service.coursespace.CourseSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The course space, the provider side (doc 20). OWNER and STAFF of the provider only; an admin gets 403 as well (the
 * member list holds students' names). Any other account gets 403 also for ids that do not exist; another provider's
 * course, announcement or event under your own provider id is a 404.
 */
@Tag(name = "Course space (provider)", description = "Announcements, events and the member list of a course")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/courses/{courseId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderCourseSpaceController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final CourseSpaceService space;

    public ProviderCourseSpaceController(CourseSpaceService space) {
        this.space = space;
    }

    // ---------------------------------------------------------------- announcements

    @Operation(summary = "Announcements of the course: pinned first, then newest (page, size up to 100)")
    @GetMapping("/announcements")
    @PreAuthorize(MEMBER)
    public PageResponse<AnnouncementResponse> listAnnouncements(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                                                @RequestParam(defaultValue = "0") @Min(0) int page,
                                                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return space.listAnnouncements(providerId, courseId, page, size);
    }

    @Operation(summary = "Post an announcement (notifies the members in the app; 409 COURSE_ARCHIVED on an archived course)")
    @PostMapping(path = "/announcements", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public AnnouncementResponse createAnnouncement(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                                   @Valid @RequestBody AnnouncementRequest request) {
        return space.createAnnouncement(providerId, courseId, request);
    }

    @Operation(summary = "One announcement")
    @GetMapping("/announcements/{announcementId}")
    @PreAuthorize(MEMBER)
    public AnnouncementResponse getAnnouncement(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID announcementId) {
        return space.getAnnouncement(providerId, courseId, announcementId);
    }

    @Operation(summary = "Replace an announcement (title, body, pinned)")
    @PutMapping(path = "/announcements/{announcementId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public AnnouncementResponse updateAnnouncement(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID announcementId,
                                                   @Valid @RequestBody AnnouncementRequest request) {
        return space.updateAnnouncement(providerId, courseId, announcementId, request);
    }

    @Operation(summary = "Delete an announcement")
    @DeleteMapping("/announcements/{announcementId}")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAnnouncement(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID announcementId) {
        space.deleteAnnouncement(providerId, courseId, announcementId);
    }

    // ---------------------------------------------------------------- events

    @Operation(summary = "Events of the course: upcoming by default (soonest first), past=true for the ones that are over (newest first)")
    @GetMapping("/events")
    @PreAuthorize(MEMBER)
    public PageResponse<EventResponse> listEvents(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                                  @RequestParam(defaultValue = "false") boolean past,
                                                  @RequestParam(defaultValue = "0") @Min(0) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return space.listEvents(providerId, courseId, past, page, size);
    }

    @Operation(summary = "Post an event (notifies the members in the app; 409 COURSE_ARCHIVED on an archived course)")
    @PostMapping(path = "/events", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public EventResponse createEvent(@PathVariable UUID providerId, @PathVariable UUID courseId, @Valid @RequestBody EventRequest request) {
        return space.createEvent(providerId, courseId, request);
    }

    @Operation(summary = "One event")
    @GetMapping("/events/{eventId}")
    @PreAuthorize(MEMBER)
    public EventResponse getEvent(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID eventId) {
        return space.getEvent(providerId, courseId, eventId);
    }

    @Operation(summary = "Replace an event")
    @PutMapping(path = "/events/{eventId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EventResponse updateEvent(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID eventId,
                                     @Valid @RequestBody EventRequest request) {
        return space.updateEvent(providerId, courseId, eventId, request);
    }

    @Operation(summary = "Delete an event")
    @DeleteMapping("/events/{eventId}")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEvent(@PathVariable UUID providerId, @PathVariable UUID courseId, @PathVariable UUID eventId) {
        space.deleteEvent(providerId, courseId, eventId);
    }

    // ---------------------------------------------------------------- members

    @Operation(summary = "Members of the space: the accepted students (names only). Remove one with POST /applications/{applicationId}/remove")
    @GetMapping("/members")
    @PreAuthorize(MEMBER)
    public PageResponse<CourseMemberResponse> listMembers(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                                          @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return space.listMembers(providerId, courseId, page, size);
    }
}
