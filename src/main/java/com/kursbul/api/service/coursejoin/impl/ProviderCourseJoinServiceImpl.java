package com.kursbul.api.service.coursejoin.impl;

import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursejoin.AcceptJoinRequest;
import com.kursbul.api.dto.coursejoin.PendingJoinCountResponse;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse.SuggestedMatch;
import com.kursbul.api.dto.coursejoin.RejectJoinRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.coursejoin.CourseJoinEntity;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.coursejoin.CourseJoinMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.coursejoin.CourseJoinRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.coursejoin.ProviderCourseJoinService;
import com.kursbul.api.service.coursejoin.support.CourseJoinNotifier;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.student.StudentEnrolmentService;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The pending joins of a provider (doc 31). The controller lets in the provider's managers only; every join and student is loaded together with
 * the provider of the path (another provider's is a 404). Accept and reject lock the join row, so two members cannot answer the same join twice.
 * The matching of a join to an existing student is always a person's choice: the API only suggests.
 */
@Service
public class ProviderCourseJoinServiceImpl implements ProviderCourseJoinService {

    private final CourseJoinRepository joins;
    private final CourseRepository courses;
    private final StudentRepository students;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final StudentEnrolmentService enrolments;
    private final CourseJoinNotifier notifier;
    private final CourseJoinMapper mapper;
    private final ActivityLogService activity;
    private final CourseJoinProperties props;
    private final Clock clock;

    public ProviderCourseJoinServiceImpl(CourseJoinRepository joins, CourseRepository courses, StudentRepository students, AccountRepository accounts,
                                         ProviderAccess access, EntitlementService entitlements, StudentEnrolmentService enrolments,
                                         CourseJoinNotifier notifier, CourseJoinMapper mapper, ActivityLogService activity,
                                         CourseJoinProperties props, Clock clock) {
        this.joins = joins;
        this.courses = courses;
        this.students = students;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.enrolments = enrolments;
        this.notifier = notifier;
        this.mapper = mapper;
        this.activity = activity;
        this.props = props;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- read (never gated)

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProviderCourseJoinResponse> list(UUID providerId, UUID courseId, CourseJoinStatus status, int page, int size) {
        access.load(providerId);
        if (courseId != null) {
            courses.findByIdAndProvider_Id(courseId, providerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        }
        Instant cutoff = clock.instant().minus(props.pendingTtl());
        Specification<CourseJoinEntity> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("course").get("provider").get("id"), providerId));
            if (courseId != null) {
                p.add(cb.equal(root.get("course").get("id"), courseId));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (status == CourseJoinStatus.PENDING) {
                p.add(cb.greaterThan(root.get("createdAt"), cutoff)); // an overdue one is expired even before the job has marked it
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return PageResponse.of(joins.findAll(spec, PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))),
                j -> response(providerId, j, cutoff));
    }

    @Override
    @Transactional(readOnly = true)
    public ProviderCourseJoinResponse get(UUID providerId, UUID joinId) {
        access.load(providerId);
        return response(providerId, find(providerId, joinId), clock.instant().minus(props.pendingTtl()));
    }

    @Override
    @Transactional(readOnly = true)
    public PendingJoinCountResponse count(UUID providerId, UUID courseId) {
        access.load(providerId);
        Instant cutoff = clock.instant().minus(props.pendingTtl());
        if (courseId != null) {
            courses.findByIdAndProvider_Id(courseId, providerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
            return new PendingJoinCountResponse(joins.countPendingOfCourse(courseId, cutoff));
        }
        return new PendingJoinCountResponse(joins.countPending(providerId, cutoff));
    }

    // ---------------------------------------------------------------- accept, reject

    @Override
    @Transactional
    public ProviderCourseJoinResponse accept(UUID providerId, UUID joinId, AcceptJoinRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        CourseJoinEntity j = lockPending(providerId, joinId);
        CourseEntity course = j.getCourse();
        if (course.getStatus() == CourseStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "An archived course takes no new students.");
        }
        AccountEntity requester = j.getAccount();
        UUID actor = Caller.accountId();
        var role = access.actorRole(providerId);

        StudentEntity s;
        boolean matched;
        if (req != null && req.studentId() != null) {
            s = students.findByIdAndProvider_Id(req.studentId(), providerId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Student not found."));
            if (s.getLinkedAccount() != null && !s.getLinkedAccount().getId().equals(requester.getId())) {
                throw new ApiException(HttpStatus.CONFLICT, "STUDENT_LINKED_TO_OTHER_ACCOUNT",
                        "This student is already linked to another account. A student can be linked to one account only.");
            }
            if (s.getStatus() != StudentStatus.ACTIVE) {
                throw new ApiException(HttpStatus.CONFLICT, "STUDENT_PASSIVE", "A passive student cannot be enrolled. Make the student active first.");
            }
            matched = true;
            if (s.getLinkedAccount() == null) {
                s.setLinkedAccount(requester); // source and appliedViaApp are never touched
                students.saveAndFlush(s);
            }
        } else {
            StudentEntity same = sameStudentOfAccount(providerId, j);
            if (same != null) {
                s = same; // the account's own student with exactly these details: no second record (same rule as an accepted application)
                matched = true;
                if (s.getStatus() == StudentStatus.PASSIVE) {
                    s.setStatus(StudentStatus.ACTIVE);
                    students.saveAndFlush(s);
                    studentLog(actor, role, providerId, s, ActivityActions.STUDENT_STATUS_CHANGED, Map.of("from", "PASSIVE", "to", "ACTIVE"));
                }
            } else {
                s = createStudent(j, course, requester, actor);
                matched = false;
                studentLog(actor, role, providerId, s, ActivityActions.STUDENT_CREATED, Map.of("source", StudentSource.JOIN_CODE.name()));
            }
        }
        boolean enrolled = enrolments.openForAcceptedJoin(course, s, actor, role, req != null && Boolean.TRUE.equals(req.keepDiscountedPrice())); // 409 COURSE_FULL rolls everything back

        j.setStatus(CourseJoinStatus.ACCEPTED);
        j.setStudent(s);
        j.setDecidedBy(accounts.getReferenceById(actor));
        j.setDecidedAt(clock.instant());
        joins.saveAndFlush(j);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", course.getId());
        details.put("studentId", s.getId());
        details.put("matched", matched);
        details.put("enrolled", enrolled);
        activity.record(actor, role, providerId, requester.getId(), ActivityActions.COURSE_JOIN_ACCEPTED, ActivityActions.TARGET_COURSE_JOIN, j.getId(), details);
        notifier.decided(j, providerId);
        return mapper.provider(j, List.of());
    }

    @Override
    @Transactional
    public ProviderCourseJoinResponse reject(UUID providerId, UUID joinId, RejectJoinRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        CourseJoinEntity j = lockPending(providerId, joinId);
        UUID actor = Caller.accountId();
        j.setStatus(CourseJoinStatus.REJECTED);
        j.setRejectReason(req == null ? null : Text.trimToNull(req.reason()));
        j.setDecidedBy(accounts.getReferenceById(actor));
        j.setDecidedAt(clock.instant());
        joins.saveAndFlush(j);
        // Whether a reason was given, never the text (doc 11).
        activity.record(actor, access.actorRole(providerId), providerId, j.getAccount().getId(), ActivityActions.COURSE_JOIN_REJECTED,
                ActivityActions.TARGET_COURSE_JOIN, j.getId(), Map.of("courseId", j.getCourse().getId(), "withReason", j.getRejectReason() != null));
        notifier.decided(j, providerId);
        return mapper.provider(j, List.of());
    }

    // ---------------------------------------------------------------- helpers

    private CourseJoinEntity find(UUID providerId, UUID joinId) {
        return joins.findByIdAndCourse_Provider_Id(joinId, providerId).orElseThrow(ProviderCourseJoinServiceImpl::joinNotFound);
    }

    /** The row is locked until the end of the transaction; it must still be PENDING and not past its 30 days. */
    private CourseJoinEntity lockPending(UUID providerId, UUID joinId) {
        CourseJoinEntity j = joins.findOfProviderForUpdate(joinId, providerId).orElseThrow(ProviderCourseJoinServiceImpl::joinNotFound);
        if (j.getStatus() != CourseJoinStatus.PENDING || !j.getCreatedAt().isAfter(clock.instant().minus(props.pendingTtl()))) {
            throw new ApiException(HttpStatus.CONFLICT, "JOIN_NOT_PENDING", "This join is no longer pending.");
        }
        return j;
    }

    private ProviderCourseJoinResponse response(UUID providerId, CourseJoinEntity j, Instant cutoff) {
        boolean open = j.getStatus() == CourseJoinStatus.PENDING && j.getCreatedAt().isAfter(cutoff);
        return mapper.provider(j, open ? suggestions(providerId, j) : List.of());
    }

    /** Students of the provider that may be the same person: same folded names and birth date, or the same guardian phone, or the account's email. */
    private List<SuggestedMatch> suggestions(UUID providerId, CourseJoinEntity j) {
        String phone = j.getGuardianPhone() == null ? "" : j.getGuardianPhone();
        String email = Text.trimToNull(j.getAccount().getEmail()) == null ? "" : j.getAccount().getEmail().toLowerCase(java.util.Locale.ROOT);
        List<UUID> ids = students.findSuggestedIds(providerId, j.getStudentBirthDate(), j.getStudentFirstName(), j.getStudentLastName(), phone, email);
        if (ids.isEmpty()) {
            return List.of();
        }
        UUID requester = j.getAccount().getId();
        String first = Text.fold(j.getStudentFirstName());
        String last = Text.fold(j.getStudentLastName());
        Map<UUID, StudentEntity> byId = new LinkedHashMap<>();
        students.findAllById(ids).forEach(s -> byId.put(s.getId(), s));
        List<SuggestedMatch> out = new ArrayList<>();
        for (UUID id : ids) {
            StudentEntity s = byId.get(id);
            if (s == null) {
                continue;
            }
            List<String> by = new ArrayList<>();
            if (s.getBirthDate().equals(j.getStudentBirthDate()) && Text.fold(s.getFirstName()).equals(first) && Text.fold(s.getLastName()).equals(last)) {
                by.add("NAME_AND_BIRTH_DATE");
            }
            if (!phone.isEmpty() && phone.equals(s.getGuardianPhone())) {
                by.add("GUARDIAN_PHONE");
            }
            if (!email.isEmpty() && (email.equalsIgnoreCase(s.getGuardianEmail()) || email.equalsIgnoreCase(s.getStudentEmail()))) {
                by.add("ACCOUNT_EMAIL");
            }
            boolean linked = s.getLinkedAccount() != null;
            boolean matchable = (!linked || s.getLinkedAccount().getId().equals(requester)) && s.getStatus() == StudentStatus.ACTIVE;
            out.add(new SuggestedMatch(s.getId(), s.getFirstName(), s.getLastName(), s.getBirthDate(), s.getStatus().name(), by, linked, matchable));
        }
        return out;
    }

    /** A student of the provider that this account is already linked to with exactly these names and birth date (compared folded), or null. */
    private StudentEntity sameStudentOfAccount(UUID providerId, CourseJoinEntity j) {
        String first = Text.fold(j.getStudentFirstName());
        String last = Text.fold(j.getStudentLastName());
        return students.findByProvider_IdAndLinkedAccount_IdAndBirthDate(providerId, j.getAccount().getId(), j.getStudentBirthDate()).stream()
                .filter(x -> Text.fold(x.getFirstName()).equals(first) && Text.fold(x.getLastName()).equals(last)).findFirst().orElse(null);
    }

    /** A new student from the join: source JOIN_CODE and appliedViaApp false (Q-L), linked to the requester's account. */
    private StudentEntity createStudent(CourseJoinEntity j, CourseEntity course, AccountEntity requester, UUID actor) {
        StudentEntity s = new StudentEntity();
        s.setProvider(course.getProvider());
        s.setFirstName(j.getStudentFirstName());
        s.setLastName(j.getStudentLastName());
        s.setBirthDate(j.getStudentBirthDate());
        s.setGender(j.getStudentGender());
        s.setSchoolGrade(course.getType() == CourseType.EDUCATION ? j.getStudentGrade() : null);
        s.setGuardianFirstName(j.getGuardianFirstName());
        s.setGuardianLastName(j.getGuardianLastName());
        s.setGuardianPhone(j.getGuardianPhone());
        s.setGuardianRelationship(j.getGuardianRelationship());
        s.setStatus(StudentStatus.ACTIVE);
        s.setOrigin(StudentSource.JOIN_CODE);
        s.setLinkedAccount(requester);
        s.setCreatedBy(accounts.getReferenceById(actor));
        return students.saveAndFlush(s);
    }

    private void studentLog(UUID actor, com.kursbul.api.entity.activitylog.enums.ActorRole role, UUID providerId, StudentEntity s, String action,
                            Map<String, Object> details) {
        UUID subject = s.getLinkedAccount() == null ? null : s.getLinkedAccount().getId();
        activity.record(actor, role, providerId, subject, action, ActivityActions.TARGET_STUDENT, s.getId(), details);
    }

    private static ApiException joinNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "JOIN_NOT_FOUND", "Join not found.");
    }
}
