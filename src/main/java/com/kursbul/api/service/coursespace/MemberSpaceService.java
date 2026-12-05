package com.kursbul.api.service.coursespace;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.EventResponse;
import java.time.Instant;
import java.util.UUID;

/**
 * The member side of the course space (doc 20), read only. The account of the path is a member of a course while it
 * has an ACCEPTED application to it. Anyone else (a stranger, a former member, an applicant not yet accepted) gets the
 * same 404 COURSE_NOT_FOUND as for a course that does not exist. The check runs on every request, so access ends the
 * moment the application leaves ACCEPTED.
 */
public interface MemberSpaceService {

    PageResponse<AnnouncementResponse> listAnnouncements(UUID accountId, UUID courseId, int page, int size);

    /** Opening an announcement marks it read for the account (once; a second opening changes nothing). */
    AnnouncementResponse getAnnouncement(UUID accountId, UUID courseId, UUID announcementId);

    /** For clients that show the whole text in a list and never open the detail route. Idempotent: 204 every time. */
    void markAnnouncementRead(UUID accountId, UUID courseId, UUID announcementId);

    PageResponse<EventResponse> listEvents(UUID accountId, UUID courseId, boolean past, int page, int size);

    /** Opening an event marks it read for the account (once; a second opening changes nothing). */
    EventResponse getEvent(UUID accountId, UUID courseId, UUID eventId);

    /** For clients that show events in a list and never open the detail route (and the combined upcoming list). Idempotent. */
    void markEventRead(UUID accountId, UUID courseId, UUID eventId);

    /** Kurslarım "Upcoming events": events not over yet (from {@code from}, default now) of every course the account is accepted in, soonest first. */
    PageResponse<EventResponse> upcomingEvents(UUID accountId, Instant from, int page, int size);
}
