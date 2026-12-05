package com.kursbul.api.service.coursespace;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursespace.AnnouncementRequest;
import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.CourseMemberResponse;
import com.kursbul.api.dto.coursespace.EventRequest;
import com.kursbul.api.dto.coursespace.EventResponse;
import java.util.UUID;

/**
 * The staff side of the course space (doc 20): announcements, events and the member list of one course. The
 * controller lets in the provider's OWNER and STAFF; every course is looked up together with the provider of the path
 * (another provider's course is a 404) and every announcement or event together with that course and provider. An
 * archived course is read-only (409 COURSE_ARCHIVED on every write).
 */
public interface CourseSpaceService {

    PageResponse<AnnouncementResponse> listAnnouncements(UUID providerId, UUID courseId, int page, int size);

    AnnouncementResponse getAnnouncement(UUID providerId, UUID courseId, UUID announcementId);

    AnnouncementResponse createAnnouncement(UUID providerId, UUID courseId, AnnouncementRequest req);

    AnnouncementResponse updateAnnouncement(UUID providerId, UUID courseId, UUID announcementId, AnnouncementRequest req);

    void deleteAnnouncement(UUID providerId, UUID courseId, UUID announcementId);

    PageResponse<EventResponse> listEvents(UUID providerId, UUID courseId, boolean past, int page, int size);

    EventResponse getEvent(UUID providerId, UUID courseId, UUID eventId);

    EventResponse createEvent(UUID providerId, UUID courseId, EventRequest req);

    EventResponse updateEvent(UUID providerId, UUID courseId, UUID eventId, EventRequest req);

    void deleteEvent(UUID providerId, UUID courseId, UUID eventId);

    /** The accepted applicants of the course (names of the students only). Removing one is the application's remove action. */
    PageResponse<CourseMemberResponse> listMembers(UUID providerId, UUID courseId, int page, int size);
}
