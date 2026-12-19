package com.kursbul.api.service.application.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;
import static com.kursbul.api.util.application.ApplicationSupport.invalidTransition;
import static com.kursbul.api.util.application.ApplicationSupport.newestFirst;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.application.ApplicantRequest;
import com.kursbul.api.dto.application.ApplicationRequest;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ApplicationSummaryResponse;
import com.kursbul.api.dto.application.ConsentsRequest;
import com.kursbul.api.dto.application.GuardianRequest;
import com.kursbul.api.dto.application.HealthRequest;
import com.kursbul.api.dto.application.MyCourseResponse;
import com.kursbul.api.dto.application.MyCourseSource;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.ConsentRecordEntity;
import com.kursbul.api.entity.account.enums.ConsentType;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.ApplicationHealthEntity;
import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.application.ApplicationMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.ConsentRecordRepository;
import com.kursbul.api.repository.application.ApplicationHealthRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.application.ApplicationService;
import com.kursbul.api.service.application.support.ApplicationNotifier;
import com.kursbul.api.service.chat.ChatEventService;
import com.kursbul.api.service.student.StudentEnrolmentService;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.service.legal.LegalText;
import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.provider.ProviderRules;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The applicant side of applications (doc 19): submit, Başvurularım, withdraw, leave, Kurslarım. The controller
 * lets in the account itself only (@access.isSelf); every application is looked up together with the account of the
 * path, so another account's application is a 404. All rules of the form (docs 03, 05, 07) are checked here, in the
 * order: course visible (404) and open (409), daily limit (429), then the form (400), then the duplicate check (409).
 */
@Service
public class ApplicationServiceImpl implements ApplicationService {

    /** An application is "active" (blocks a second one for the same applicant) in these statuses (doc 05). */
    static final Set<ApplicationStatus> ACTIVE = EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW,
            ApplicationStatus.TRYOUT_PENDING, ApplicationStatus.ACCEPTED);
    static final Set<ApplicationStatus> WITHDRAWABLE = EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW,
            ApplicationStatus.TRYOUT_PENDING);
    private static final LocalDate EARLIEST_BIRTH_DATE = LocalDate.of(1900, 1, 1);
    private static final Duration LIMIT_WINDOW = Duration.ofHours(24);

    private final ApplicationRepository applications;
    private final ApplicationHealthRepository healthRows;
    private final ConsentRecordRepository consents;
    private final AccountRepository accounts;
    private final CourseRepository courses;
    private final EntityManager em;
    private final ApplicationMapper mapper;
    private final ApplicationNotifier notifier;
    private final ActivityLogService activity;
    private final StudentEnrolmentService studentEnrolments;
    private final CourseEnrolmentRepository enrolments;
    private final FieldEncryptor encryptor;
    private final RateLimitProperties limits;
    private final Clock clock;
    private final LegalService legal;
    private final PublicVisibilitySql publicSql;
    private final ChatEventService chatEvents;

    public ApplicationServiceImpl(ApplicationRepository applications, ApplicationHealthRepository healthRows, ConsentRecordRepository consents,
                                  AccountRepository accounts, CourseRepository courses, EntityManager em, ApplicationMapper mapper,
                                  ApplicationNotifier notifier, ActivityLogService activity, FieldEncryptor encryptor,
                                  RateLimitProperties limits, Clock clock, LegalService legal, PublicVisibilitySql publicSql,
                                  StudentEnrolmentService studentEnrolments, CourseEnrolmentRepository enrolments, ChatEventService chatEvents) {
        this.applications = applications;
        this.healthRows = healthRows;
        this.consents = consents;
        this.accounts = accounts;
        this.courses = courses;
        this.em = em;
        this.mapper = mapper;
        this.notifier = notifier;
        this.activity = activity;
        this.encryptor = encryptor;
        this.limits = limits;
        this.clock = clock;
        this.legal = legal;
        this.publicSql = publicSql;
        this.studentEnrolments = studentEnrolments;
        this.enrolments = enrolments;
        this.chatEvents = chatEvents;
    }

    // ---------------------------------------------------------------- submit

    @Override
    @Transactional
    public ApplicationResponse submit(UUID accountId, ApplicationRequest req) {
        AccountEntity account = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        Instant now = clock.instant();

        // 1. The course: public (else the same 404 as a missing one) and open for applications.
        CourseEntity course = publicCourse(req.courseId());
        if (!Boolean.TRUE.equals(course.getAcceptingApplications())) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_NOT_ACCEPTING_APPLICATIONS", "This course is not accepting applications now.");
        }
        // 2. The daily limit (every application of the last 24 hours counts, whatever its status).
        if (applications.countByAccount_IdAndSubmittedAtAfter(accountId, now.minus(LIMIT_WINDOW)) >= limits.applicationsPerAccountPerDay()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "APPLICATION_LIMIT_REACHED",
                    "You have reached the limit of " + limits.applicationsPerAccountPerDay() + " applications in 24 hours. Try again later.",
                    LIMIT_WINDOW.toSeconds());
        }

        // 3. The form.
        ApplicantRequest ap = req.applicant();
        LocalDate today = mapper.today();
        if (ap.birthDate().isBefore(EARLIEST_BIRTH_DATE) || ap.birthDate().isAfter(today)) {
            throw bad("INVALID_BIRTH_DATE", "The birth date is not valid.");
        }
        int age = ApplicationMapper.ageOn(ap.birthDate(), today);
        boolean minor = age < 18;
        String phone = ProviderRules.normalizePhone(ap.phone());
        checkRelationship(account, req.relationship(), ap);
        Short grade = checkCourseFit(course, ap, age);
        boolean guardianNeeded = minor;
        checkGuardian(req.guardian(), guardianNeeded);
        boolean sports = course.getType() == CourseType.SPORTS;
        checkHealth(req.health(), sports);
        ConsentsRequest c = req.consents();
        if (minor && !Boolean.TRUE.equals(c.guardianConsent())) {
            throw bad("GUARDIAN_CONSENT_REQUIRED", "The guardian's consent is required for an applicant under 18.");
        }
        if (req.health() != null && !Boolean.TRUE.equals(c.healthDataConsent())) {
            throw bad("HEALTH_CONSENT_REQUIRED", "Consent for the health data is required.");
        }
        // Every text must be at its current version (docs/26). A version for a block that is not sent is ignored.
        legal.requireCurrent(LegalText.PRIVACY, c.privacyNoticeVersion());
        if (req.health() != null) {
            requireVersion(LegalText.HEALTH_CONSENT, "healthConsentVersion", c.healthConsentVersion());
        }
        if (minor) {
            requireVersion(LegalText.GUARDIAN, "guardianVersion", c.guardianVersion());
        }
        boolean hasWarnings = Text.trimToNull(course.getHealthWarnings()) != null;
        if (hasWarnings && !Boolean.TRUE.equals(req.healthWarningsAcknowledged())) {
            throw bad("HEALTH_WARNINGS_NOT_ACKNOWLEDGED", "Confirm that you have read the health warnings of the course.");
        }

        // 4. One active application per applicant and course.
        String first = Text.fold(ap.firstName());
        String last = Text.fold(ap.lastName());
        boolean duplicate = applications.findByCourse_IdAndAccount_IdAndApplicantBirthDateAndStatusIn(course.getId(), accountId, ap.birthDate(), ACTIVE)
                .stream().anyMatch(x -> Text.fold(x.getApplicantFirstName()).equals(first) && Text.fold(x.getApplicantLastName()).equals(last));
        if (duplicate) {
            throw duplicate();
        }

        // 5. Save. The unique index (fold_tr) catches two requests racing past the check above.
        ApplicationEntity a = new ApplicationEntity();
        a.setCourse(course);
        a.setCourseNameSnapshot(course.getName());
        a.setProviderNameSnapshot(course.getProvider().getName());
        a.setAccount(account);
        a.setStatus(ApplicationStatus.SUBMITTED);
        a.setApplicantFirstName(ap.firstName());
        a.setApplicantLastName(ap.lastName());
        a.setApplicantBirthDate(ap.birthDate());
        a.setApplicantGender(ap.gender());
        a.setApplicantPhone(phone);
        a.setApplicantGrade(grade);
        a.setRelationship(req.relationship());
        if (guardianNeeded) {
            GuardianRequest g = req.guardian();
            a.setGuardianFirstName(g.firstName());
            a.setGuardianLastName(g.lastName());
            a.setGuardianPhone(ProviderRules.normalizePhone(g.phone()));
            a.setGuardianRelationship(g.relationship());
        }
        a.setNotes(Text.trimToNull(req.notes()));
        if (hasWarnings) {
            a.setHealthWarningsAcknowledgedAt(now);
        }
        try {
            applications.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {
            throw duplicate();
        }
        if (req.health() != null) {
            saveHealth(a, req.health());
        }
        // Each consent row stores the version of its own text.
        saveConsent(a, account, ConsentType.PRIVACY_NOTICE, c.privacyNoticeVersion(), now);
        if (minor) {
            saveConsent(a, account, ConsentType.GUARDIAN_FOR_MINOR, c.guardianVersion(), now);
        }
        if (req.health() != null) {
            saveConsent(a, account, ConsentType.HEALTH_DATA, c.healthConsentVersion(), now);
        }

        // Field names and flags only, never values (doc 11).
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseType", course.getType().name());
        details.put("minor", minor);
        details.put("healthData", req.health() != null);
        activity.record(accountId, ActorRole.USER, course.getProvider().getId(), accountId, ActivityActions.APPLICATION_SUBMITTED,
                ActivityActions.TARGET_APPLICATION, a.getId(), details);
        notifier.submitted(a, course.getProvider().getId());
        // The first step line of the thread with the provider (doc 21): same transaction, quiet.
        chatEvents.recordStep(a, course.getProvider().getId());
        return mapper.detail(a, false);
    }

    // ---------------------------------------------------------------- read

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ApplicationSummaryResponse> list(UUID accountId, ApplicationStatus status, int page, int size) {
        Page<ApplicationEntity> result = applications.findAll(ofAccount(accountId, status), newestFirst(page, size));
        ApplicationMapper.ConversationIds threads = mapper.conversationIds(result.getContent());
        return PageResponse.of(result, a -> mapper.summary(a, threads.of(a)));
    }

    @Override
    @Transactional(readOnly = true)
    public ApplicationResponse get(UUID accountId, UUID applicationId) {
        return mapper.detail(find(accountId, applicationId), false);
    }

    /**
     * Kurslarım: the union of (a) the ACCEPTED applications whose course still exists and (b) the open enrolments of students
     * linked to the account (accepted join codes, students the kurum matched, students enrolled by hand; the same rule as the
     * course space, doc 31). An enrolment that an application of (a) opened is skipped, and so is one for the same person (same
     * course, names and birth date) as an accepted application, so nobody is listed twice. Newest first (accepted time of an
     * application, creation time of an enrolment). The merged list is paged in memory: an account has few courses.
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<MyCourseResponse> myCourses(UUID accountId, int page, int size) {
        List<ApplicationEntity> accepted = applications.findAll(ofAccount(accountId, ApplicationStatus.ACCEPTED)
                .and((root, q, cb) -> cb.isNotNull(root.get("course"))));
        Set<UUID> listedApplications = new HashSet<>();
        Set<String> listedPeople = new HashSet<>();
        List<Row> rows = new ArrayList<>();
        for (ApplicationEntity a : accepted) {
            listedApplications.add(a.getId());
            listedPeople.add(personKey(a.getCourse().getId(), a.getApplicantFirstName(), a.getApplicantLastName(), a.getApplicantBirthDate()));
            rows.add(new Row(a.getAcceptedAt() != null ? a.getAcceptedAt() : a.getSubmittedAt(), a.getId(), new MyCourseResponse(a.getId(),
                    a.getCourse().getId(), a.getCourse().getType(), a.getCourse().getLessonFormat(), a.getCourseNameSnapshot(),
                    a.getCourse().getProvider().getId(), a.getProviderNameSnapshot(), a.getApplicantFirstName(), a.getApplicantLastName(), MyCourseSource.APPLICATION, null, null)));
        }
        for (CourseEnrolmentEntity e : enrolments.findOpenOfLinkedAccount(accountId)) {
            StudentEntity s = e.getStudent();
            CourseEntity c = e.getCourse();
            if (e.getApplication() != null && listedApplications.contains(e.getApplication().getId())
                    || listedPeople.contains(personKey(c.getId(), s.getFirstName(), s.getLastName(), s.getBirthDate()))) {
                continue;
            }
            rows.add(new Row(e.getCreatedAt(), e.getId(), new MyCourseResponse(null, c.getId(), c.getType(), c.getLessonFormat(), c.getName(),
                    c.getProvider().getId(), c.getProvider().getName(), s.getFirstName(), s.getLastName(), MyCourseSource.ENROLMENT, s.getId(), e.getStartDate())));
        }
        rows.sort(Comparator.comparing(Row::at, Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
                .thenComparing(Row::id, Comparator.reverseOrder()));
        int from = (int) Math.min((long) page * size, rows.size());
        int to = Math.min(from + size, rows.size());
        List<MyCourseResponse> items = rows.subList(from, to).stream().map(Row::response).toList();
        return new PageResponse<>(items, page, size, rows.size(), (rows.size() + size - 1) / size);
    }

    private record Row(Instant at, UUID id, MyCourseResponse response) {
    }

    private static String personKey(UUID courseId, String first, String last, LocalDate birthDate) {
        return courseId + "|" + Text.fold(first) + "|" + Text.fold(last) + "|" + birthDate;
    }

    // ---------------------------------------------------------------- withdraw / leave

    @Override
    @Transactional
    public ApplicationResponse withdraw(UUID accountId, UUID applicationId) {
        ApplicationEntity a = find(accountId, applicationId);
        if (!WITHDRAWABLE.contains(a.getStatus())) {
            throw invalidTransition("An application can only be withdrawn before a decision.");
        }
        return endByApplicant(a, ApplicationStatus.WITHDRAWN);
    }

    @Override
    @Transactional
    public ApplicationResponse leave(UUID accountId, UUID applicationId) {
        ApplicationEntity a = find(accountId, applicationId);
        if (a.getStatus() != ApplicationStatus.ACCEPTED) {
            throw invalidTransition("Only an accepted application can be left.");
        }
        return endByApplicant(a, ApplicationStatus.LEFT);
    }

    @Override
    @Transactional
    public void withdrawHealthConsent(UUID accountId, UUID applicationId) {
        ApplicationEntity a = find(accountId, applicationId);
        List<ConsentRecordEntity> active = consents.findByApplication_IdAndConsentTypeAndWithdrawnAtIsNull(a.getId(), ConsentType.HEALTH_DATA);
        if (active.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "HEALTH_CONSENT_NOT_FOUND", "There is no active health data consent for this application.");
        }
        Instant now = clock.instant();
        active.forEach(r -> r.setWithdrawnAt(now));
        consents.saveAll(active);
        healthRows.findById(a.getId()).ifPresent(healthRows::delete);
        healthRows.flush();
        UUID providerId = a.getCourse() == null ? null : a.getCourse().getProvider().getId();
        // No health value in the log (doc 11): the ids come from the target and the actor.
        activity.record(accountId, ActorRole.USER, providerId, accountId, ActivityActions.APPLICATION_HEALTH_CONSENT_WITHDRAWN,
                ActivityActions.TARGET_APPLICATION, a.getId(), Map.of());
        if (providerId != null) {
            notifier.healthConsentWithdrawn(a, providerId);
        }
    }

    private ApplicationResponse endByApplicant(ApplicationEntity a, ApplicationStatus to) {
        ApplicationStatus from = a.getStatus();
        a.setStatus(to);
        a.setFinalStatusAt(clock.instant());
        applications.saveAndFlush(a);
        UUID providerId = a.getCourse() == null ? null : a.getCourse().getProvider().getId();
        activity.record(a.getAccount().getId(), ActorRole.USER, providerId, a.getAccount().getId(), ActivityActions.APPLICATION_STATUS_CHANGED,
                ActivityActions.TARGET_APPLICATION, a.getId(), Map.of("from", from.name(), "to", to.name()));
        if (to == ApplicationStatus.LEFT && a.getCourse() != null) {
            // The enrolment that the acceptance opened ends with it (doc 30).
            studentEnrolments.closeForEndedApplication(a, a.getAccount().getId(), ActorRole.USER);
        }
        if (providerId != null) {
            notifier.endedByApplicant(a, providerId);
            chatEvents.recordStep(a, providerId);
        }
        return mapper.detail(a, false);
    }

    // ---------------------------------------------------------------- rules

    private ApplicationEntity find(UUID accountId, UUID applicationId) {
        return applications.findByIdAndAccount_Id(applicationId, accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application not found."));
    }

    /** A course that is not public (draft, archived, inactive provider) answers exactly like one that does not exist. */
    private CourseEntity publicCourse(UUID courseId) {
        Number visible = (Number) em.createNativeQuery("select count(*) from course c join provider p on p.id = c.provider_id where c.id = :id and "
                + publicSql.coursePublic()).setParameter("id", courseId).getSingleResult();
        if (visible.longValue() == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
        return courses.findById(courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    /**
     * SELF means the applicant is the account holder: same first name, last name (case and Turkish letters ignored) and
     * birth date as the account. Other relationships have no check (an account holder may also apply for a relative).
     */
    private static void checkRelationship(AccountEntity account, ApplicantRelationship relationship, ApplicantRequest ap) {
        if (relationship != ApplicantRelationship.SELF) {
            return;
        }
        boolean same = Text.fold(account.getFirstName()).equals(Text.fold(ap.firstName()))
                && Text.fold(account.getLastName()).equals(Text.fold(ap.lastName()))
                && account.getBirthDate().equals(ap.birthDate());
        if (!same) {
            throw bad("SELF_APPLICANT_MISMATCH", "For \"self\" the applicant must be the account holder: same name and birth date as the account.");
        }
    }

    /** Age or grade range and gender (hard blocks, doc 03 / Q20 / Q46). Returns the grade to store (EDUCATION only). */
    private static Short checkCourseFit(CourseEntity course, ApplicantRequest ap, int age) {
        boolean education = course.getType() == CourseType.EDUCATION;
        if (!education) {
            if (ap.grade() != null) {
                throw bad("GRADE_EDUCATION_ONLY", "The school grade is only asked for education courses.");
            }
            Short min = course.getAgeMin();
            Short max = course.getAgeMax();
            if (min != null && age < min || max != null && age > max) {
                throw bad("AGE_OUT_OF_RANGE", "This course is for ages " + min + (max == null ? " and over." : "-" + max + "."));
            }
            if (course.getType() == CourseType.SPORTS && course.getGender() != CourseGender.ALL
                    && !course.getGender().name().equals(ap.gender().name())) {
                throw bad("GENDER_MISMATCH", "This course is for "
                        + (course.getGender() == CourseGender.MALE ? "boys and men" : "girls and women") + " only.");
            }
            return null;
        }
        if (ap.grade() == null) {
            throw bad("GRADE_REQUIRED", "The school grade (1 to 12, 13 = university) is required for education courses.");
        }
        if (!Boolean.TRUE.equals(course.getAllGradeLevels())
                && (ap.grade() < course.getGradeMin() || ap.grade() > course.getGradeMax())) {
            throw bad("GRADE_OUT_OF_RANGE", "This course is for grades " + course.getGradeMin() + "-" + course.getGradeMax() + ".");
        }
        return ap.grade().shortValue();
    }

    /** Required (all four fields, validated by the DTO) for an applicant under 18; refused for an adult. */
    private static void checkGuardian(GuardianRequest guardian, boolean needed) {
        if (needed && guardian == null) {
            throw bad("GUARDIAN_REQUIRED", "The guardian's details are required for an applicant under 18.");
        }
        if (!needed && guardian != null) {
            throw bad("GUARDIAN_NOT_ALLOWED", "Guardian details are only for an applicant under 18.");
        }
    }

    /**
     * The health block is optional for every course type (owner decision 2026-12-06). Height and weight are SPORTS only,
     * and come both or neither (the database has the same check).
     */
    private static void checkHealth(HealthRequest health, boolean sports) {
        if (!sports && health != null && (health.heightCm() != null || health.weightKg() != null)) {
            throw bad("BODY_MEASURES_SPORTS_ONLY", "Height and weight are only asked for sports courses.");
        }
        if (health != null && (health.heightCm() == null) != (health.weightKg() == null)) {
            throw bad("BODY_MEASURES_BOTH_OR_NONE", "Send height and weight together, or leave both out.");
        }
        if (health != null && !Boolean.TRUE.equals(health.hasSupportNeeds()) && Text.trimToNull(health.supportNeedsText()) != null) {
            throw bad("SUPPORT_NEEDS_TEXT_WITHOUT_NEEDS", "Describe support needs only when the answer is yes.");
        }
    }

    private void saveHealth(ApplicationEntity a, HealthRequest h) {
        ApplicationHealthEntity row = new ApplicationHealthEntity();
        row.setApplication(a);
        row.setHeightCm(h.heightCm() == null ? null : h.heightCm().shortValue());
        row.setWeightKg(h.weightKg());
        row.setHasSupportNeeds(h.hasSupportNeeds());
        String text = Text.trimToNull(h.supportNeedsText());
        row.setSupportNeedsText(text == null ? null : encryptor.encrypt(text));
        healthRows.saveAndFlush(row);
    }

    /** The text version of a block that was sent: required (400 VERSION_REQUIRED) and the current one (400 LEGAL_VERSION_OUTDATED). */
    private void requireVersion(LegalText text, String field, String version) {
        if (Text.trimToNull(version) == null) {
            throw bad("VERSION_REQUIRED", "Send " + field + " (the version of the " + text.label() + " the applicant accepted).");
        }
        legal.requireCurrent(text, version);
    }

    private void saveConsent(ApplicationEntity a, AccountEntity account, ConsentType type, String version, Instant now) {
        ConsentRecordEntity r = new ConsentRecordEntity();
        r.setAccount(account);
        r.setApplication(a);
        r.setConsentType(type);
        r.setTextVersion(version);
        r.setGivenAt(now);
        consents.save(r);
    }

    // ---------------------------------------------------------------- helpers

    static Specification<ApplicationEntity> ofAccount(UUID accountId, ApplicationStatus status) {
        return (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("account").get("id"), accountId));
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    private static ApiException duplicate() {
        return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_APPLICATION", "There is already an active application for this applicant to this course.");
    }
}
