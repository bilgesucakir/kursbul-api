package com.kursbul.api.service.application.impl;

import com.kursbul.api.dto.application.ApplicationListSort;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ProviderApplicationSummaryResponse;
import com.kursbul.api.dto.application.RejectRequest;
import com.kursbul.api.dto.application.RemoveRequest;
import com.kursbul.api.dto.application.TryoutInviteRequest;
import com.kursbul.api.dto.application.VersionRequest;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.application.ApplicationMapper;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.application.ProviderApplicationService;
import com.kursbul.api.service.application.support.ApplicationNotifier;
import com.kursbul.api.service.chat.ChatEventService;
import com.kursbul.api.service.student.StudentEnrolmentService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.SortSupport;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.application.ApplicationSupport;
import com.kursbul.api.util.provider.ProviderSupport;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The provider side of applications (doc 19). The controller lets in the provider's managers (OWNER and STAFF, doc 09
 * Q4b); this class looks every application up together with the provider id of the path (another provider's
 * application or course is a 404), and holds the status machine in one place ({@link #transition}).
 */
@Service
public class ProviderApplicationServiceImpl implements ProviderApplicationService {

    private static final Set<ApplicationStatus> BEFORE_DECISION = EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW);
    private static final Set<ApplicationStatus> REJECTABLE = EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW,
            ApplicationStatus.TRYOUT_PENDING);

    private final ApplicationRepository applications;
    private final CourseRepository courses;
    private final ProviderAccess access;
    private final ApplicationMapper mapper;
    private final ApplicationNotifier notifier;
    private final ActivityLogService activity;
    private final StudentEnrolmentService studentEnrolments;
    private final ChatEventService chatEvents;
    private final Clock clock;

    public ProviderApplicationServiceImpl(ApplicationRepository applications, CourseRepository courses, ProviderAccess access,
                                          ApplicationMapper mapper, ApplicationNotifier notifier, ActivityLogService activity,
                                          StudentEnrolmentService studentEnrolments, ChatEventService chatEvents, Clock clock) {
        this.applications = applications;
        this.courses = courses;
        this.access = access;
        this.mapper = mapper;
        this.notifier = notifier;
        this.activity = activity;
        this.studentEnrolments = studentEnrolments;
        this.chatEvents = chatEvents;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- read

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProviderApplicationSummaryResponse> list(UUID providerId, UUID courseId, ApplicationStatus status, Boolean unseen, String q,
                                                                  ApplicationListSort sort, int page, int size) {
        access.load(providerId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404, not an empty page
        }
        String needle = Text.trimToNull(q) == null ? null : "%" + Text.escapeLike(Text.fold(Text.normalizeName(q))) + "%";
        Specification<ApplicationEntity> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("course").get("provider").get("id"), providerId));
            if (courseId != null) {
                p.add(cb.equal(root.get("course").get("id"), courseId));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (Boolean.TRUE.equals(unseen)) {
                p.add(cb.isNull(root.get("providerSeenAt")));
            }
            if (needle != null) {
                Expression<String> name = cb.concat(cb.concat(root.<String>get("applicantFirstName"), " "), root.<String>get("applicantLastName"));
                p.add(cb.like(SortSupport.fold(cb, name), needle, '\\'));
            }
            if (SortSupport.isRowQuery(query)) {
                query.orderBy(listOrder(sort, root, cb));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<ApplicationEntity> result = applications.findAll(spec, PageRequest.of(page, size));
        ApplicationMapper.ConversationIds threads = mapper.conversationIds(result.getContent());
        return PageResponse.of(result, a -> mapper.providerSummary(a, threads.of(a)));
    }

    /** The fixed whitelist (doc 19); the last orders are tie breakers so a page never repeats or skips a row. */
    private static List<Order> listOrder(ApplicationListSort sort, Root<ApplicationEntity> root, CriteriaBuilder cb) {
        ApplicationListSort s = sort == null ? ApplicationListSort.NEWEST : sort;
        Path<String> first = root.get("applicantFirstName");
        Path<String> last = root.get("applicantLastName");
        return switch (s) {
            case NEWEST -> List.of(cb.desc(root.get("submittedAt")), cb.desc(root.get("id")));
            case OLDEST -> List.of(cb.asc(root.get("submittedAt")), cb.asc(root.get("id")));
            case NAME_ASC -> List.of(cb.asc(SortSupport.fold(cb, first)), cb.asc(SortSupport.fold(cb, last)), cb.asc(first), cb.asc(last),
                    cb.asc(root.get("id")));
            case NAME_DESC -> List.of(cb.desc(SortSupport.fold(cb, first)), cb.desc(SortSupport.fold(cb, last)), cb.desc(first), cb.desc(last),
                    cb.desc(root.get("id")));
            case STATUS -> List.of(cb.asc(statusRank(root, cb)), cb.desc(root.get("submittedAt")), cb.desc(root.get("id")));
        };
    }

    /** The status as its place in the flow (the enum order), not as text. */
    private static Expression<Integer> statusRank(Root<ApplicationEntity> root, CriteriaBuilder cb) {
        CriteriaBuilder.Case<Integer> rank = cb.selectCase();
        for (ApplicationStatus s : ApplicationStatus.values()) {
            rank = rank.when(cb.equal(root.get("status"), s), s.ordinal());
        }
        return rank.otherwise(ApplicationStatus.values().length);
    }

    /** Opening an application marks it seen for the whole provider, the first time only (nobody is stored as "who"). */
    @Override
    @Transactional
    public ApplicationResponse get(UUID providerId, UUID applicationId) {
        access.load(providerId);
        ApplicationEntity a = find(providerId, applicationId);
        applications.markSeenByProvider(a.getId(), clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        return mapper.detail(a, true);
    }

    // ---------------------------------------------------------------- status changes

    @Override
    @Transactional
    public ApplicationResponse review(UUID providerId, UUID applicationId, VersionRequest req) {
        ApplicationEntity a = load(providerId, applicationId, req.version());
        requireFrom(a, EnumSet.of(ApplicationStatus.SUBMITTED), "Only an application that has not been looked at can be put in review.");
        return transition(providerId, a, ApplicationStatus.IN_REVIEW, null);
    }

    @Override
    @Transactional
    public ApplicationResponse inviteToTryout(UUID providerId, UUID applicationId, TryoutInviteRequest req) {
        ApplicationEntity a = load(providerId, applicationId, req.version());
        if (!Boolean.TRUE.equals(a.getCourse().getTryoutRequired())) {
            throw new ApiException(HttpStatus.CONFLICT, "TRYOUT_NOT_REQUIRED", "This course has no tryouts.");
        }
        requireFrom(a, BEFORE_DECISION, "Only an application that is submitted or in review can be invited to the tryout.");
        if (!req.tryoutAt().isAfter(clock.instant())) {
            throw ApplicationSupport.bad("TRYOUT_DATE_IN_PAST", "The tryout date must be in the future.");
        }
        return transition(providerId, a, ApplicationStatus.TRYOUT_PENDING, x -> {
            x.setTryoutAt(req.tryoutAt());
            x.setTryoutPlace(req.tryoutPlace().trim());
            x.setTryoutNotes(Text.trimToNull(req.tryoutNotes()));
        });
    }

    @Override
    @Transactional
    public ApplicationResponse accept(UUID providerId, UUID applicationId, VersionRequest req) {
        ApplicationEntity a = load(providerId, applicationId, req.version());
        if (Boolean.TRUE.equals(a.getCourse().getTryoutRequired())) {
            requireFrom(a, EnumSet.of(ApplicationStatus.TRYOUT_PENDING), "For a course with tryouts, an application can only be accepted after the tryout invitation.");
        } else {
            requireFrom(a, BEFORE_DECISION, "Only an application that is submitted or in review can be accepted.");
        }
        return transition(providerId, a, ApplicationStatus.ACCEPTED, null);
    }

    @Override
    @Transactional
    public ApplicationResponse reject(UUID providerId, UUID applicationId, RejectRequest req) {
        ApplicationEntity a = load(providerId, applicationId, req.version());
        requireFrom(a, REJECTABLE, "Only an application before acceptance can be rejected.");
        return transition(providerId, a, ApplicationStatus.REJECTED, x -> {
            x.setRejectionReason(req.reason());
            x.setRejectionNote(Text.trimToNull(req.note()));
        });
    }

    @Override
    @Transactional
    public ApplicationResponse remove(UUID providerId, UUID applicationId, RemoveRequest req) {
        ApplicationEntity a = load(providerId, applicationId, req.version());
        requireFrom(a, EnumSet.of(ApplicationStatus.ACCEPTED), "Only an accepted student can be removed from the course.");
        return transition(providerId, a, ApplicationStatus.REMOVED, x -> x.setRemovalReasonNote(Text.trimToNull(req.note())));
    }

    // ---------------------------------------------------------------- the one place a provider changes a status

    private ApplicationResponse transition(UUID providerId, ApplicationEntity a, ApplicationStatus to, java.util.function.Consumer<ApplicationEntity> extra) {
        Instant now = clock.instant();
        ApplicationStatus from = a.getStatus();
        a.setStatus(to);
        if (extra != null) {
            extra.accept(a);
        }
        if (a.getFirstResponseAt() == null) {
            a.setFirstResponseAt(now);
        }
        if (to == ApplicationStatus.ACCEPTED) {
            a.setAcceptedAt(now.truncatedTo(java.time.temporal.ChronoUnit.MICROS)); // the database keeps microseconds
        }
        if (to == ApplicationStatus.REJECTED || to == ApplicationStatus.REMOVED) {
            a.setFinalStatusAt(now);
        }
        applications.saveAndFlush(a);

        // Names of fields and enum values only, never the notes or any personal value (doc 11).
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", from.name());
        details.put("to", to.name());
        if (a.getRejectionReason() != null && to == ApplicationStatus.REJECTED) {
            details.put("reason", a.getRejectionReason().name());
        }
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, a.getAccount().getId(),
                ActivityActions.APPLICATION_STATUS_CHANGED, ActivityActions.TARGET_APPLICATION, a.getId(), details);
        // The student and the enrolment follow the application (doc 30), whatever the plan of the provider is.
        if (to == ApplicationStatus.ACCEPTED) {
            studentEnrolments.openForAcceptedApplication(a, Caller.accountId(), access.actorRole(providerId));
        } else if (to == ApplicationStatus.REMOVED) {
            studentEnrolments.closeForEndedApplication(a, Caller.accountId(), access.actorRole(providerId));
        }
        if (to == ApplicationStatus.TRYOUT_PENDING) {
            notifier.tryoutInvited(a);
        } else {
            notifier.statusChanged(a);
        }
        // A quiet step line in the thread with the user (doc 21), in the same transaction.
        chatEvents.recordStep(a, providerId);
        return mapper.detail(a, true);
    }

    // ---------------------------------------------------------------- helpers

    private ApplicationEntity find(UUID providerId, UUID applicationId) {
        return applications.findByIdAndCourse_Provider_Id(applicationId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application not found."));
    }

    private CourseEntity findCourse(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    /** Loads the application (404 when it is not one of this provider's) and checks the version the provider read. */
    private ApplicationEntity load(UUID providerId, UUID applicationId, Integer version) {
        access.load(providerId);
        ApplicationEntity a = find(providerId, applicationId);
        if (version == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Send the version you are changing.");
        }
        if (!version.equals(a.getVersion())) {
            throw ProviderSupport.staleVersion();
        }
        return a;
    }

    private static void requireFrom(ApplicationEntity a, Set<ApplicationStatus> allowed, String message) {
        if (!allowed.contains(a.getStatus())) {
            throw ApplicationSupport.invalidTransition(message);
        }
    }
}
