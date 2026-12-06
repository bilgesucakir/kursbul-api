package com.kursbul.api.service.coursespace.impl;

import static com.kursbul.api.util.coursespace.CourseSpaceSorts.ANNOUNCEMENT_ORDER;
import static com.kursbul.api.util.coursespace.CourseSpaceSorts.PAST_ORDER;
import static com.kursbul.api.util.coursespace.CourseSpaceSorts.UPCOMING_ORDER;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursespace.AnnouncementRequest;
import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.CourseMemberResponse;
import com.kursbul.api.dto.coursespace.EventRequest;
import com.kursbul.api.dto.coursespace.EventResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.coursespace.AnnouncementEntity;
import com.kursbul.api.entity.coursespace.CourseEventEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.coursespace.CourseSpaceMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.coursespace.AnnouncementRepository;
import com.kursbul.api.repository.coursespace.CourseEventRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.coursespace.CourseSpaceReadService;
import com.kursbul.api.service.coursespace.CourseSpaceService;
import com.kursbul.api.service.coursespace.support.CourseSpaceNotifier;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.provider.ProviderRules;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The staff side of the course space (doc 20): announcements, events and the member list of one course. The
 * controller lets in the provider's OWNER and STAFF; every course is looked up together with the provider of the path
 * (another provider's course is a 404) and every announcement or event together with that course and provider. An
 * archived course is read-only (409 COURSE_ARCHIVED on every write).
 */
@Service
public class CourseSpaceServiceImpl implements CourseSpaceService {

    private static final Duration POST_WINDOW = Duration.ofHours(1);

    private final AnnouncementRepository announcements;
    private final CourseEventRepository events;
    private final CourseRepository courses;
    private final ApplicationRepository applications;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final CourseSpaceNotifier notifier;
    private final CourseSpaceReadService reads;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;
    private final EntitlementService entitlements;

    public CourseSpaceServiceImpl(AnnouncementRepository announcements, CourseEventRepository events, CourseRepository courses,
                                  ApplicationRepository applications, AccountRepository accounts, ProviderAccess access,
                                  CourseSpaceNotifier notifier, CourseSpaceReadService reads, ActivityLogService activity,
                                  RateLimiter rateLimiter, RateLimitProperties limits, Clock clock, EntitlementService entitlements) {
        this.entitlements = entitlements;
        this.reads = reads;
        this.announcements = announcements;
        this.events = events;
        this.courses = courses;
        this.applications = applications;
        this.accounts = accounts;
        this.access = access;
        this.notifier = notifier;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- announcements

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AnnouncementResponse> listAnnouncements(UUID providerId, UUID courseId, int page, int size) {
        course(providerId, courseId);
        Page<AnnouncementEntity> found = announcements.findByCourse_Id(courseId, PageRequest.of(page, size, ANNOUNCEMENT_ORDER));
        // Two queries for the whole page (read counts grouped by announcement, and the audience), never one per row.
        CourseSpaceReadService.Counts counts = reads.announcementCounts(courseId, found.getContent().stream().map(AnnouncementEntity::getId).toList());
        return PageResponse.of(found, a -> CourseSpaceMapper.announcement(a, counts));
    }

    @Override
    @Transactional(readOnly = true)
    public AnnouncementResponse getAnnouncement(UUID providerId, UUID courseId, UUID announcementId) {
        course(providerId, courseId);
        AnnouncementEntity a = findAnnouncement(providerId, courseId, announcementId);
        return CourseSpaceMapper.announcement(a, reads.announcementCounts(courseId, List.of(a.getId())));
    }

    @Override
    @Transactional
    public AnnouncementResponse createAnnouncement(UUID providerId, UUID courseId, AnnouncementRequest req) {
        CourseEntity course = writableCourse(providerId, courseId);
        limitPosts();
        AnnouncementEntity a = new AnnouncementEntity();
        a.setCourse(course);
        a.setAuthorAccount(accounts.getReferenceById(Caller.accountId()));
        fill(a, req);
        announcements.saveAndFlush(a);
        int notified = notifier.newAnnouncement(course, a.getId());
        Map<String, Object> details = details(courseId);
        details.put("pinned", a.getPinned());
        details.put("notified", notified);
        record(providerId, ActivityActions.ANNOUNCEMENT_CREATED, ActivityActions.TARGET_ANNOUNCEMENT, a.getId(), details);
        return CourseSpaceMapper.announcement(a, reads.announcementCounts(courseId, List.of(a.getId())));
    }

    @Override
    @Transactional
    public AnnouncementResponse updateAnnouncement(UUID providerId, UUID courseId, UUID announcementId, AnnouncementRequest req) {
        writableCourse(providerId, courseId);
        AnnouncementEntity a = findAnnouncement(providerId, courseId, announcementId);
        fill(a, req);
        announcements.saveAndFlush(a);
        Map<String, Object> details = details(courseId);
        details.put("pinned", a.getPinned());
        record(providerId, ActivityActions.ANNOUNCEMENT_UPDATED, ActivityActions.TARGET_ANNOUNCEMENT, a.getId(), details);
        return CourseSpaceMapper.announcement(a, reads.announcementCounts(courseId, List.of(a.getId())));
    }

    @Override
    @Transactional
    public void deleteAnnouncement(UUID providerId, UUID courseId, UUID announcementId) {
        writableCourse(providerId, courseId);
        AnnouncementEntity a = findAnnouncement(providerId, courseId, announcementId);
        announcements.delete(a);
        announcements.flush();
        record(providerId, ActivityActions.ANNOUNCEMENT_DELETED, ActivityActions.TARGET_ANNOUNCEMENT, announcementId, details(courseId));
    }

    // ---------------------------------------------------------------- events

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> listEvents(UUID providerId, UUID courseId, boolean past, int page, int size) {
        course(providerId, courseId);
        Page<CourseEventEntity> result = past
                ? events.findPast(courseId, clock.instant(), PageRequest.of(page, size, PAST_ORDER))
                : events.findUpcoming(courseId, clock.instant(), PageRequest.of(page, size, UPCOMING_ORDER));
        CourseSpaceReadService.Counts counts = reads.eventCounts(courseId, result.getContent().stream().map(CourseEventEntity::getId).toList());
        return PageResponse.of(result, e -> CourseSpaceMapper.event(e, counts));
    }

    @Override
    @Transactional(readOnly = true)
    public EventResponse getEvent(UUID providerId, UUID courseId, UUID eventId) {
        course(providerId, courseId);
        CourseEventEntity e = findEvent(providerId, courseId, eventId);
        return CourseSpaceMapper.event(e, reads.eventCounts(courseId, List.of(e.getId())));
    }

    @Override
    @Transactional
    public EventResponse createEvent(UUID providerId, UUID courseId, EventRequest req) {
        CourseEntity course = writableCourse(providerId, courseId);
        entitlements.require(providerId, com.kursbul.api.entity.plan.enums.FeatureKey.COURSE_SPACE_EVENTS);
        limitPosts();
        CourseEventEntity e = new CourseEventEntity();
        e.setCourse(course);
        e.setAuthorAccount(accounts.getReferenceById(Caller.accountId()));
        fill(e, req);
        events.saveAndFlush(e);
        int notified = notifier.newEvent(course, e.getId());
        Map<String, Object> details = details(courseId);
        details.put("notified", notified);
        record(providerId, ActivityActions.EVENT_CREATED, ActivityActions.TARGET_EVENT, e.getId(), details);
        return CourseSpaceMapper.event(e, reads.eventCounts(courseId, List.of(e.getId())));
    }

    @Override
    @Transactional
    public EventResponse updateEvent(UUID providerId, UUID courseId, UUID eventId, EventRequest req) {
        writableCourse(providerId, courseId);
        entitlements.require(providerId, com.kursbul.api.entity.plan.enums.FeatureKey.COURSE_SPACE_EVENTS);
        CourseEventEntity e = findEvent(providerId, courseId, eventId);
        fill(e, req);
        events.saveAndFlush(e);
        record(providerId, ActivityActions.EVENT_UPDATED, ActivityActions.TARGET_EVENT, e.getId(), details(courseId));
        return CourseSpaceMapper.event(e, reads.eventCounts(courseId, List.of(e.getId())));
    }

    @Override
    @Transactional
    public void deleteEvent(UUID providerId, UUID courseId, UUID eventId) {
        writableCourse(providerId, courseId);
        CourseEventEntity e = findEvent(providerId, courseId, eventId);
        events.delete(e);
        events.flush();
        record(providerId, ActivityActions.EVENT_DELETED, ActivityActions.TARGET_EVENT, eventId, details(courseId));
    }

    // ---------------------------------------------------------------- members

    /** The accepted applicants of the course (names of the students only). Removing one is the application's remove action. */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<CourseMemberResponse> listMembers(UUID providerId, UUID courseId, int page, int size) {
        course(providerId, courseId);
        Pageable p = PageRequest.of(page, size, Sort.by(Sort.Order.asc("applicantFirstName"), Sort.Order.asc("applicantLastName"), Sort.Order.asc("id")));
        return PageResponse.of(applications.findByCourse_IdAndStatus(courseId, ApplicationStatus.ACCEPTED, p), CourseSpaceMapper::member);
    }

    // ---------------------------------------------------------------- helpers

    /** The provider exists and owns the course; a foreign or missing course is 404 COURSE_NOT_FOUND. */
    private CourseEntity course(UUID providerId, UUID courseId) {
        access.load(providerId);
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    /** Like {@link #course} and the course must not be archived: an archived space is read-only for the staff. */
    private CourseEntity writableCourse(UUID providerId, UUID courseId) {
        CourseEntity c = course(providerId, courseId);
        if (c.getStatus() == CourseStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "The course is archived, its space can only be read.");
        }
        return c;
    }

    private void limitPosts() {
        rateLimiter.check("course-space-post", Caller.accountId().toString(), limits.courseSpacePostsPerAccountPerHour(), POST_WINDOW);
    }

    private AnnouncementEntity findAnnouncement(UUID providerId, UUID courseId, UUID id) {
        return announcements.findByIdAndCourse_IdAndCourse_Provider_Id(id, courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ANNOUNCEMENT_NOT_FOUND", "Announcement not found."));
    }

    private CourseEventEntity findEvent(UUID providerId, UUID courseId, UUID id) {
        return events.findByIdAndCourse_IdAndCourse_Provider_Id(id, courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND", "Event not found."));
    }

    private static void fill(AnnouncementEntity a, AnnouncementRequest req) {
        a.setTitle(req.title().trim());
        a.setBody(req.body().trim());
        a.setPinned(Boolean.TRUE.equals(req.pinned()));
    }

    private static void fill(CourseEventEntity e, EventRequest req) {
        if (req.endsAt() != null && req.endsAt().isBefore(req.startsAt())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EVENT_END_BEFORE_START", "The event cannot end before it starts.");
        }
        e.setTitle(req.title().trim());
        e.setStartsAt(req.startsAt());
        e.setEndsAt(req.endsAt());
        e.setPlace(Text.trimToNull(req.place()));
        e.setDescription(Text.trimToNull(req.description()));
        e.setLinkUrl(ProviderRules.httpUrl(req.linkUrl(), 300));
    }

    /** Ids, flags and counts only (doc 11): never a title, a body or a place. */
    private static Map<String, Object> details(UUID courseId) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("courseId", courseId.toString());
        return d;
    }

    private void record(UUID providerId, String action, String targetType, UUID targetId, Map<String, Object> details) {
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, action, targetType, targetId, details);
    }
}
