package com.kursbul.api.service.coursejoin.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.application.ConsentsRequest;
import com.kursbul.api.dto.application.GuardianRequest;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursejoin.CourseJoinRequest;
import com.kursbul.api.dto.coursejoin.CourseJoinResponse;
import com.kursbul.api.dto.coursejoin.JoinCodeLookupRequest;
import com.kursbul.api.dto.coursejoin.JoinCodeLookupResponse;
import com.kursbul.api.dto.coursejoin.JoinStudentRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.coursejoin.CourseJoinCodeEntity;
import com.kursbul.api.entity.coursejoin.CourseJoinEntity;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.coursejoin.CourseJoinMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.coursejoin.CourseJoinCodeRepository;
import com.kursbul.api.repository.coursejoin.CourseJoinRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.coursejoin.CourseJoinService;
import com.kursbul.api.service.coursejoin.support.CourseJoinNotifier;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.service.legal.LegalText;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.coursejoin.JoinCodes;
import com.kursbul.api.util.provider.ProviderRules;
import com.kursbul.api.util.student.StudentRules;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Joining a course with a code, the user side (doc 31). The controller lets in the account itself only; every join is looked up together with
 * the account of the path (another account's is a 404). Order of checks in {@link #create}: rate limits (every lookup and join counts, wrong codes
 * too), the code (one generic 404 for a wrong, expired or disabled code), the daily limit (429), the form (400), the duplicates (409).
 * The code alone gives nothing: a join is PENDING and has no access until a kurum member accepts it.
 */
@Service
public class CourseJoinServiceImpl implements CourseJoinService {

    private static final Set<ApplicationStatus> OPEN_APPLICATION = EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW,
            ApplicationStatus.TRYOUT_PENDING, ApplicationStatus.ACCEPTED);
    private static final LocalDate EARLIEST_BIRTH_DATE = LocalDate.of(1900, 1, 1);
    private static final Duration LIMIT_WINDOW = Duration.ofHours(24);

    private final CourseJoinRepository joins;
    private final CourseJoinCodeRepository codes;
    private final AccountRepository accounts;
    private final StudentRepository students;
    private final CourseEnrolmentRepository enrolments;
    private final ApplicationRepository applications;
    private final EntitlementService entitlements;
    private final LegalService legal;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final CourseJoinProperties props;
    private final CourseJoinNotifier notifier;
    private final CourseJoinMapper mapper;
    private final ActivityLogService activity;
    private final Clock clock;

    public CourseJoinServiceImpl(CourseJoinRepository joins, CourseJoinCodeRepository codes, AccountRepository accounts, StudentRepository students,
                                 CourseEnrolmentRepository enrolments, ApplicationRepository applications, EntitlementService entitlements, LegalService legal, RateLimiter rateLimiter,
                                 RateLimitProperties limits, CourseJoinProperties props, CourseJoinNotifier notifier, CourseJoinMapper mapper,
                                 ActivityLogService activity, Clock clock) {
        this.joins = joins;
        this.codes = codes;
        this.accounts = accounts;
        this.students = students;
        this.enrolments = enrolments;
        this.applications = applications;
        this.entitlements = entitlements;
        this.legal = legal;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.props = props;
        this.notifier = notifier;
        this.mapper = mapper;
        this.activity = activity;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- lookup

    @Override
    @Transactional(readOnly = true)
    public JoinCodeLookupResponse lookup(UUID accountId, JoinCodeLookupRequest req, String ip) {
        limit(accountId, ip);
        CourseEntity c = resolve(req.code()).getCourse();
        boolean education = c.getType() == CourseType.EDUCATION;
        boolean sports = c.getType() == CourseType.SPORTS;
        boolean genderRule = sports && c.getGender() != null && c.getGender() != CourseGender.ALL;
        return new JoinCodeLookupResponse(c.getId(), c.getName(), c.getProvider().getName(), c.getType(), c.getLessonFormat(),
                education ? null : c.getAgeMin(), education ? null : c.getAgeMax(), sports ? c.getGender() : null, genderRule, education,
                education ? c.getGradeMin() : null, education ? c.getGradeMax() : null, education && Boolean.TRUE.equals(c.getAllGradeLevels()));
    }

    // ---------------------------------------------------------------- create

    @Override
    @Transactional
    public CourseJoinResponse create(UUID accountId, CourseJoinRequest req, String ip) {
        limit(accountId, ip);
        AccountEntity account = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        Instant now = clock.instant();
        CourseEntity course = resolve(req.code()).getCourse();
        if (joins.countByAccount_IdAndCreatedAtAfter(accountId, now.minus(LIMIT_WINDOW)) >= limits.courseJoinsPerAccountPerDay()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "JOIN_LIMIT_REACHED",
                    "You have reached the limit of " + limits.courseJoinsPerAccountPerDay() + " joins in 24 hours. Try again later.", LIMIT_WINDOW.toSeconds());
        }

        // The form: the same hard blocks as an application (doc 03), the guardian under 18, the consents of the application form.
        JoinStudentRequest st = req.student();
        LocalDate today = StudentRules.today(clock);
        if (st.birthDate().isBefore(EARLIEST_BIRTH_DATE) || st.birthDate().isAfter(today)) {
            throw bad("INVALID_BIRTH_DATE", "The birth date is not valid.");
        }
        boolean minor = StudentRules.ageOn(st.birthDate(), today) < 18;
        boolean education = course.getType() == CourseType.EDUCATION;
        if (!education && st.grade() != null) {
            throw bad("GRADE_EDUCATION_ONLY", "The school grade is only asked for education courses.");
        }
        StudentEntity probe = new StudentEntity(); // the shared fit rules read a student: this one is only a carrier of three values
        probe.setBirthDate(st.birthDate());
        probe.setGender(st.gender());
        probe.setSchoolGrade(st.grade() == null ? null : st.grade().shortValue());
        StudentRules.checkCourseFit(course, probe, today);
        GuardianRequest g = req.guardian();
        if (minor && g == null) {
            throw bad("GUARDIAN_REQUIRED", "The guardian's details are required for a student under 18.");
        }
        if (!minor && g != null) {
            throw bad("GUARDIAN_NOT_ALLOWED", "Guardian details are only for a student under 18.");
        }
        ConsentsRequest c = req.consents();
        if (minor && !Boolean.TRUE.equals(c.guardianConsent())) {
            throw bad("GUARDIAN_CONSENT_REQUIRED", "The guardian's consent is required for a student under 18.");
        }
        legal.requireCurrent(LegalText.PRIVACY, c.privacyNoticeVersion());
        if (minor) {
            if (Text.trimToNull(c.guardianVersion()) == null) {
                throw bad("VERSION_REQUIRED", "Send guardianVersion (the version of the " + LegalText.GUARDIAN.label() + " the guardian accepted).");
            }
            legal.requireCurrent(LegalText.GUARDIAN, c.guardianVersion());
        }

        // Duplicates: one open join per student and course; nobody joins a course they are already in or have applied to.
        String first = Text.fold(st.firstName());
        String last = Text.fold(st.lastName());
        boolean samePerson = joins.findByCourse_IdAndAccount_IdAndStudentBirthDateAndStatus(course.getId(), accountId, st.birthDate(), CourseJoinStatus.PENDING)
                .stream().anyMatch(x -> Text.fold(x.getStudentFirstName()).equals(first) && Text.fold(x.getStudentLastName()).equals(last));
        if (samePerson) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_JOIN", "There is already a pending join for this student in this course.");
        }
        boolean enrolled = students.findByProvider_IdAndLinkedAccount_IdAndBirthDate(course.getProvider().getId(), accountId, st.birthDate()).stream()
                .anyMatch(s -> Text.fold(s.getFirstName()).equals(first) && Text.fold(s.getLastName()).equals(last) && hasOpenEnrolment(s, course));
        if (enrolled) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ENROLLED", "This student is already in this course.");
        }
        boolean applied = applications.findByCourse_IdAndAccount_IdAndApplicantBirthDateAndStatusIn(course.getId(), accountId, st.birthDate(), OPEN_APPLICATION)
                .stream().anyMatch(x -> Text.fold(x.getApplicantFirstName()).equals(first) && Text.fold(x.getApplicantLastName()).equals(last));
        if (applied) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_APPLIED", "There is already an application for this student to this course.");
        }

        CourseJoinEntity j = new CourseJoinEntity();
        j.setCourse(course);
        j.setAccount(account);
        j.setStatus(CourseJoinStatus.PENDING);
        j.setStudentFirstName(st.firstName());
        j.setStudentLastName(st.lastName());
        j.setStudentBirthDate(st.birthDate());
        j.setStudentGender(st.gender());
        j.setStudentGrade(probe.getSchoolGrade());
        if (minor) {
            j.setGuardianFirstName(g.firstName());
            j.setGuardianLastName(g.lastName());
            j.setGuardianPhone(ProviderRules.normalizePhone(g.phone()));
            j.setGuardianRelationship(g.relationship());
            j.setGuardianVersion(c.guardianVersion());
            j.setGuardianConsentAt(now);
        }
        j.setPrivacyNoticeVersion(c.privacyNoticeVersion());
        try {
            joins.saveAndFlush(j);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_JOIN", "There is already a pending join for this student in this course.");
        }
        UUID providerId = course.getProvider().getId();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", course.getId());
        details.put("minor", minor);
        activity.record(accountId, ActorRole.USER, providerId, accountId, ActivityActions.COURSE_JOIN_SUBMITTED, ActivityActions.TARGET_COURSE_JOIN, j.getId(), details);
        notifier.submitted(j, providerId);
        return mapper.own(j);
    }

    // ---------------------------------------------------------------- read, withdraw

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CourseJoinResponse> list(UUID accountId, CourseJoinStatus status, int page, int size) {
        Specification<CourseJoinEntity> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("account").get("id"), accountId));
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return PageResponse.of(joins.findAll(spec, PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))), mapper::own);
    }

    @Override
    @Transactional(readOnly = true)
    public CourseJoinResponse get(UUID accountId, UUID joinId) {
        return mapper.own(joins.findByIdAndAccount_Id(joinId, accountId).orElseThrow(CourseJoinServiceImpl::joinNotFound));
    }

    @Override
    @Transactional
    public CourseJoinResponse withdraw(UUID accountId, UUID joinId) {
        // The row is locked: a withdraw and an accept of the same join cannot both win.
        CourseJoinEntity j = joins.findOfAccountForUpdate(joinId, accountId).orElseThrow(CourseJoinServiceImpl::joinNotFound);
        if (j.getStatus() != CourseJoinStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "JOIN_NOT_PENDING", "Only a pending join can be withdrawn.");
        }
        j.setStatus(CourseJoinStatus.WITHDRAWN);
        j.setDecidedAt(clock.instant());
        joins.saveAndFlush(j);
        UUID providerId = j.getCourse().getProvider().getId();
        activity.record(accountId, ActorRole.USER, providerId, accountId, ActivityActions.COURSE_JOIN_WITHDRAWN, ActivityActions.TARGET_COURSE_JOIN, j.getId(),
                Map.of("courseId", j.getCourse().getId()));
        notifier.withdrawn(j, providerId);
        return mapper.own(j);
    }

    // ---------------------------------------------------------------- helpers

    /** Every lookup and every join counts, whether the code is right or not, so codes cannot be guessed (per IP and per account). */
    private void limit(UUID accountId, String ip) {
        rateLimiter.check("join-code-ip", ip, limits.joinCodePerIp(), limits.joinCodeWindow());
        rateLimiter.check("join-code-account", accountId.toString(), limits.joinCodePerAccount(), limits.joinCodeWindow());
    }

    /**
     * The code row, or one generic 404 for every reason: a code that cannot be a code, an unknown one, a disabled one, one past its end date,
     * an archived course, a provider switched off by the platform, a course on hold, and a provider whose plan has no student management
     * (nobody could accept the join). The message never says which.
     */
    private CourseJoinCodeEntity resolve(String typed) {
        String code = JoinCodes.normalize(typed);
        CourseJoinCodeEntity row = code == null ? null : codes.findByCode(code).orElse(null);
        if (row == null || !row.isEnabled() || !row.getExpiresAt().isAfter(clock.instant())) {
            throw invalidCode();
        }
        CourseEntity course = row.getCourse();
        if (course.getStatus() == CourseStatus.ARCHIVED || course.getAdminHoldAt() != null || !Boolean.TRUE.equals(course.getProvider().getActive())
                || !entitlements.check(course.getProvider().getId(), FeatureKey.STUDENT_MANAGEMENT)) {
            throw invalidCode();
        }
        return row;
    }

    private boolean hasOpenEnrolment(StudentEntity s, CourseEntity course) {
        return enrolments.findByCourse_IdAndStudent_IdAndEndDateIsNull(course.getId(), s.getId()).isPresent();
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.NOT_FOUND, "JOIN_CODE_NOT_FOUND", "This code is not valid.");
    }

    private static ApiException joinNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "JOIN_NOT_FOUND", "Join not found.");
    }
}
