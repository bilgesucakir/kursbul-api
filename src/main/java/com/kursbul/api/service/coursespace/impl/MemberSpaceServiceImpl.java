package com.kursbul.api.service.coursespace.impl;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.EventResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.coursespace.AnnouncementEntity;
import com.kursbul.api.entity.coursespace.CourseEventEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.coursespace.CourseSpaceMapper;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.coursespace.AnnouncementRepository;
import com.kursbul.api.repository.coursespace.CourseEventRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.service.coursespace.CourseSpaceReadService;
import com.kursbul.api.service.coursespace.MemberSpaceService;
import com.kursbul.api.util.coursespace.CourseSpaceSorts;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The member side of the course space (doc 20), read only. The account of the path is a member of a course while it
 * has an ACCEPTED application to it, or is linked to a student with an open enrolment in it (doc 31).
 * Anyone else (a stranger, a former member, an applicant not yet accepted) gets the
 * same 404 COURSE_NOT_FOUND as for a course that does not exist. The check runs on every request, so access ends the
 * moment the application leaves ACCEPTED.
 */
@Service
public class MemberSpaceServiceImpl implements MemberSpaceService {

    private final ApplicationRepository applications;
    private final AnnouncementRepository announcements;
    private final CourseEventRepository events;
    private final CourseSpaceReadService reads;
    private final Clock clock;
    private final CourseEnrolmentRepository enrolments;

    public MemberSpaceServiceImpl(ApplicationRepository applications, AnnouncementRepository announcements, CourseEventRepository events,
                                  CourseSpaceReadService reads, Clock clock,
                                  CourseEnrolmentRepository enrolments) {
        this.enrolments = enrolments;
        this.reads = reads;
        this.applications = applications;
        this.announcements = announcements;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AnnouncementResponse> listAnnouncements(UUID accountId, UUID courseId, int page, int size) {
        requireMember(accountId, courseId);
        return PageResponse.of(announcements.findByCourse_Id(courseId, PageRequest.of(page, size, CourseSpaceSorts.ANNOUNCEMENT_ORDER)),
                CourseSpaceMapper::announcement);
    }

    /** Opening an announcement marks it read for the account (once; a second opening changes nothing). */
    @Override
    @Transactional
    public AnnouncementResponse getAnnouncement(UUID accountId, UUID courseId, UUID announcementId) {
        requireMember(accountId, courseId);
        AnnouncementEntity a = findAnnouncement(courseId, announcementId);
        reads.markAnnouncement(a.getId(), accountId);
        return CourseSpaceMapper.announcement(a);
    }

    /** For clients that show the whole text in a list and never open the detail route. Idempotent: 204 every time. */
    @Override
    @Transactional
    public void markAnnouncementRead(UUID accountId, UUID courseId, UUID announcementId) {
        requireMember(accountId, courseId);
        reads.markAnnouncement(findAnnouncement(courseId, announcementId).getId(), accountId);
    }

    private AnnouncementEntity findAnnouncement(UUID courseId, UUID announcementId) {
        return announcements.findByIdAndCourse_Id(announcementId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ANNOUNCEMENT_NOT_FOUND", "Announcement not found."));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> listEvents(UUID accountId, UUID courseId, boolean past, int page, int size) {
        requireMember(accountId, courseId);
        var result = past
                ? events.findPast(courseId, clock.instant(), PageRequest.of(page, size, CourseSpaceSorts.PAST_ORDER))
                : events.findUpcoming(courseId, clock.instant(), PageRequest.of(page, size, CourseSpaceSorts.UPCOMING_ORDER));
        return PageResponse.of(result, CourseSpaceMapper::event);
    }

    /** Opening an event marks it read for the account (once; a second opening changes nothing). */
    @Override
    @Transactional
    public EventResponse getEvent(UUID accountId, UUID courseId, UUID eventId) {
        requireMember(accountId, courseId);
        CourseEventEntity e = findEvent(courseId, eventId);
        reads.markEvent(e.getId(), accountId);
        return CourseSpaceMapper.event(e);
    }

    /** For clients that show events in a list and never open the detail route (and the combined upcoming list). Idempotent. */
    @Override
    @Transactional
    public void markEventRead(UUID accountId, UUID courseId, UUID eventId) {
        requireMember(accountId, courseId);
        reads.markEvent(findEvent(courseId, eventId).getId(), accountId);
    }

    private CourseEventEntity findEvent(UUID courseId, UUID eventId) {
        return events.findByIdAndCourse_Id(eventId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND", "Event not found."));
    }

    /** Kurslarım "Upcoming events": events not over yet (from {@code from}, default now) of every course the account is accepted in, soonest first. */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> upcomingEvents(UUID accountId, Instant from, int page, int size) {
        Instant start = from == null ? clock.instant() : from;
        return PageResponse.of(events.findOfMemberCourses(accountId, ApplicationStatus.ACCEPTED, start,
                PageRequest.of(page, size, CourseSpaceSorts.UPCOMING_ORDER)), CourseSpaceMapper::event);
    }

    private void requireMember(UUID accountId, UUID courseId) {
        // A member: an accepted application, or a student linked to the account with an open enrolment (a join the kurum accepted, doc 31).
        if (!applications.existsByAccount_IdAndCourse_IdAndStatus(accountId, courseId, ApplicationStatus.ACCEPTED)
                && !enrolments.existsOpenOfLinkedAccount(courseId, accountId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
    }
}
