package com.kursbul.api.service.student.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.student.EndEnrolmentRequest;
import com.kursbul.api.dto.student.EnrolRequest;
import com.kursbul.api.dto.student.EnrolmentResponse;
import com.kursbul.api.dto.student.EnrolmentUpdateRequest;
import com.kursbul.api.dto.student.StudentCountsResponse;
import com.kursbul.api.dto.student.StudentCreateRequest;
import com.kursbul.api.dto.student.StudentListSort;
import com.kursbul.api.dto.student.StudentResponse;
import com.kursbul.api.dto.student.StudentStatusRequest;
import com.kursbul.api.dto.student.StudentSummaryResponse;
import com.kursbul.api.dto.student.StudentUpdateRequest;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.student.StudentMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.dues.DuesPaymentRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.student.StudentService;
import com.kursbul.api.util.SortSupport;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.provider.ProviderSupport;
import com.kursbul.api.util.student.StudentRules;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The students of a provider (doc 30). The controller lets in the provider's managers only; this class loads every student and course
 * together with the provider id of the path, gates the writes with {@code STUDENT_MANAGEMENT}, and checks the rules in one place.
 */
@Service
public class StudentServiceImpl implements StudentService {


    private final StudentRepository students;
    private final CourseEnrolmentRepository enrolments;
    private final CourseRepository courses;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final StudentMapper mapper;
    private final ActivityLogService activity;
    private final EntityManager em;
    private final Clock clock;
    private final DuesPaymentRepository dues;
    private final com.kursbul.api.repository.equipment.EquipmentLoanRepository equipmentLoans;

    public StudentServiceImpl(StudentRepository students, CourseEnrolmentRepository enrolments, CourseRepository courses,
                              DuesPaymentRepository dues, AccountRepository accounts, ProviderAccess access, EntitlementService entitlements, StudentMapper mapper,
                              ActivityLogService activity, EntityManager em, Clock clock,
                              com.kursbul.api.repository.equipment.EquipmentLoanRepository equipmentLoans) {
        this.students = students;
        this.enrolments = enrolments;
        this.courses = courses;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.mapper = mapper;
        this.activity = activity;
        this.em = em;
        this.clock = clock;
        this.dues = dues;
        this.equipmentLoans = equipmentLoans;
    }

    // ---------------------------------------------------------------- read (never gated)

    @Override
    @Transactional(readOnly = true)
    public PageResponse<StudentSummaryResponse> list(UUID providerId, UUID courseId, StudentStatus status, StudentSource source,
                                                     Boolean appliedViaApp, String q, StudentListSort sort, int page, int size) {
        access.load(providerId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404, not an empty page
        }
        Specification<StudentEntity> spec = filter(providerId, courseId, status, source, appliedViaApp, q, sort, true);
        Page<StudentEntity> result = students.findAll(spec, PageRequest.of(page, size));
        Map<UUID, List<CourseEnrolmentEntity>> open = result.isEmpty() ? Map.of()
                : enrolments.findOpenOf(result.getContent().stream().map(StudentEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(e -> e.getStudent().getId()));
        return PageResponse.of(result, s -> mapper.summary(s, open.getOrDefault(s.getId(), List.of())));
    }

    @Override
    @Transactional(readOnly = true)
    public StudentCountsResponse counts(UUID providerId, UUID courseId, StudentSource source, Boolean appliedViaApp, String q) {
        access.load(providerId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404, not zeros
        }
        Map<StudentStatus, Long> byStatus = new java.util.EnumMap<>(StudentStatus.class);
        long total = 0;
        for (StudentStatus s : StudentStatus.values()) {
            long n = students.count(filter(providerId, courseId, s, source, appliedViaApp, q, null, false));
            byStatus.put(s, n);
            total += n;
        }
        return new StudentCountsResponse(total, byStatus);
    }

    /** The list filters as one query condition; {@code ordered} adds the sort (row queries only), the counts leave it out. */
    private Specification<StudentEntity> filter(UUID providerId, UUID courseId, StudentStatus status, StudentSource source, Boolean appliedViaApp,
                                                String q, StudentListSort sort, boolean ordered) {
        String needle = Text.trimToNull(q) == null ? null : "%" + Text.escapeLike(Text.fold(Text.normalizeName(q))) + "%";
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("provider").get("id"), providerId));
            if (courseId != null) {
                Subquery<Integer> open = query.subquery(Integer.class);
                Root<CourseEnrolmentEntity> e = open.from(CourseEnrolmentEntity.class);
                open.select(cb.literal(1)).where(cb.equal(e.get("student"), root), cb.equal(e.get("course").get("id"), courseId),
                        cb.isNull(e.get("endDate")));
                p.add(cb.exists(open));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (source != null) {
                p.add(cb.equal(root.get("source"), source));
            }
            if (appliedViaApp != null) {
                p.add(cb.equal(root.get("appliedViaApp"), appliedViaApp));
            }
            if (needle != null) {
                Expression<String> full = cb.concat(cb.concat(root.<String>get("firstName"), " "), root.<String>get("lastName"));
                p.add(cb.like(SortSupport.fold(cb, full), needle, '\\'));
            }
            if (ordered && SortSupport.isRowQuery(query)) {
                query.orderBy(listOrder(sort, courseId, root, query, cb));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    /** The fixed whitelist; the last orders are tie breakers so a page never repeats or skips a row. */
    private static List<Order> listOrder(StudentListSort sort, UUID courseId, Root<StudentEntity> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        StudentListSort s = sort == null ? StudentListSort.NAME_ASC : sort;
        Path<String> first = root.get("firstName");
        Path<String> last = root.get("lastName");
        return switch (s) {
            case NAME_ASC -> List.of(cb.asc(SortSupport.fold(cb, first)), cb.asc(SortSupport.fold(cb, last)), cb.asc(first), cb.asc(last),
                    cb.asc(root.get("id")));
            case NAME_DESC -> List.of(cb.desc(SortSupport.fold(cb, first)), cb.desc(SortSupport.fold(cb, last)), cb.desc(first), cb.desc(last),
                    cb.desc(root.get("id")));
            case NEWEST -> List.of(cb.desc(root.get("createdAt")), cb.desc(root.get("id")));
            // A later birth date is a lower age.
            case AGE_ASC -> thenByName(List.of(cb.desc(root.get("birthDate"))), root, cb);
            case AGE_DESC -> thenByName(List.of(cb.asc(root.get("birthDate"))), root, cb);
            case COURSE_ASC, COURSE_DESC -> thenByName(List.of(
                    cb.asc(cb.<Integer>selectCase().when(cb.isNull(openCourseName(courseId, root, query, cb)), 1).otherwise(0)),
                    SortSupport.order(cb, openCourseName(courseId, root, query, cb), s == StudentListSort.COURSE_ASC)), root, cb);
        };
    }

    private static List<Order> thenByName(List<Order> main, Root<StudentEntity> root, CriteriaBuilder cb) {
        List<Order> orders = new ArrayList<>(main);
        orders.addAll(List.of(cb.asc(SortSupport.fold(cb, root.get("firstName"))), cb.asc(SortSupport.fold(cb, root.get("lastName"))), cb.asc(root.get("id"))));
        return orders;
    }

    /**
     * One course name per student for the sort: the first by name of the open enrolments (only {@code courseId} when the list is filtered by it),
     * null when there is none. A subquery and not a join, so a student with several courses is still one row.
     */
    private static Subquery<String> openCourseName(UUID courseId, Root<StudentEntity> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<String> name = query.subquery(String.class);
        Root<CourseEnrolmentEntity> e = name.from(CourseEnrolmentEntity.class);
        List<Predicate> where = new ArrayList<>(List.of(cb.equal(e.get("student"), root), cb.isNull(e.get("endDate"))));
        if (courseId != null) {
            where.add(cb.equal(e.get("course").get("id"), courseId));
        }
        return name.select(cb.least(SortSupport.fold(cb, e.get("course").get("name")))).where(where.toArray(new Predicate[0]));
    }

    @Override
    @Transactional(readOnly = true)
    public StudentResponse get(UUID providerId, UUID studentId) {
        access.load(providerId);
        StudentEntity s = findStudent(providerId, studentId);
        return mapper.detail(s, enrolments.findByStudent_IdOrderByStartDateDescIdDesc(s.getId()));
    }

    // ---------------------------------------------------------------- create, update, status, delete

    @Override
    @Transactional
    public StudentResponse create(UUID providerId, StudentCreateRequest req) {
        ProviderEntity provider = access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        LocalDate today = StudentRules.today(clock);

        StudentEntity s = new StudentEntity();
        s.setProvider(provider);
        StudentRules.apply(s, req, today);
        s.setStatus(StudentStatus.ACTIVE);
        s.setOrigin(StudentSource.MANUAL);
        s.setCreatedBy(accounts.getReferenceById(Caller.accountId()));

        // Every course is checked before anything is saved (an error in the third one leaves nothing behind).
        List<Planned> chosen = new ArrayList<>();
        for (EnrolRequest want : wantedCourses(req)) {
            CourseEntity c = findCourse(providerId, want.courseId());
            requireEnrollable(c);
            LocalDate start = want.startDate() == null ? today : want.startDate();
            if (!StudentRules.believable(start) || start.isAfter(today.plusDays(366))) {
                throw bad("INVALID_START_DATE", "The start date is not valid.");
            }
            checkFirstDues(want.firstDuesPeriodStart());
            StudentRules.checkCourseFit(c, s, today);
            boolean keep = Boolean.TRUE.equals(want.keepDiscountedPrice());
            java.math.BigDecimal personal = keep ? DuesRules.keptDiscountedPrice(c, today) : null;
            chosen.add(new Planned(c, start, want.firstDuesPeriodStart(), personal, keep));
        }
        chosen.sort(java.util.Comparator.comparing(x -> x.course().getId())); // the same lock order for every request
        chosen.forEach(x -> requireRoom(x.course()));

        students.saveAndFlush(s);
        Map<String, Object> created = new LinkedHashMap<>();
        created.put("source", StudentSource.MANUAL.name());
        created.put("courses", chosen.size());
        log(providerId, s, ActivityActions.STUDENT_CREATED, created);
        List<CourseEnrolmentEntity> rows = new ArrayList<>();
        for (Planned x : chosen) {
            rows.add(open(s, x.course(), x.start(), x.firstDues(), x.personalAmount()));
            Map<String, Object> enrolled = enrolledDetails(x.course());
            if (x.keep()) {
                enrolled.put("keptDiscountedPrice", true);
            }
            log(providerId, s, ActivityActions.STUDENT_ENROLLED, enrolled);
        }
        return mapper.detail(s, rows);
    }

    /** One checked enrolment of a new student, ready to be saved. */
    private record Planned(CourseEntity course, LocalDate start, LocalDate firstDues, java.math.BigDecimal personalAmount, boolean keep) {
    }

    /**
     * The courses of a create request: the entries of {@code courses} first, then the plain ids of {@code courseIds} that are not already in it
     * (the old shape: start today, regular price). The same course twice in {@code courses} is refused; more than 20 together too.
     */
    private static List<EnrolRequest> wantedCourses(StudentCreateRequest req) {
        Map<UUID, EnrolRequest> byCourse = new LinkedHashMap<>();
        for (EnrolRequest e : req.courses() == null ? List.<EnrolRequest>of() : req.courses()) {
            if (byCourse.put(e.courseId(), e) != null) {
                throw bad("DUPLICATE_COURSE", "The same course is listed twice in courses.");
            }
        }
        for (UUID id : req.courseIds() == null ? List.<UUID>of() : new ArrayList<>(new LinkedHashSet<>(req.courseIds()))) {
            byCourse.putIfAbsent(id, new EnrolRequest(id, null, null, null));
        }
        if (byCourse.size() > 20) {
            throw bad("TOO_MANY_COURSES", "A student can be enrolled in at most 20 courses at once.");
        }
        return new ArrayList<>(byCourse.values());
    }

    @Override
    @Transactional
    public StudentResponse update(UUID providerId, UUID studentId, StudentUpdateRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        StudentEntity s = findStudent(providerId, studentId);
        if (!req.version().equals(s.getVersion())) {
            throw ProviderSupport.staleVersion();
        }
        Map<String, Object> before = fields(s);
        StudentRules.apply(s, req, StudentRules.today(clock));
        Map<String, Object> after = fields(s);
        List<String> changed = after.keySet().stream().filter(k -> !Objects.equals(before.get(k), after.get(k))).toList();
        students.saveAndFlush(s);
        // Names of the changed fields only, never the values (doc 11).
        log(providerId, s, ActivityActions.STUDENT_UPDATED, Map.of("fields", changed));
        return mapper.detail(s, enrolments.findByStudent_IdOrderByStartDateDescIdDesc(s.getId()));
    }

    @Override
    @Transactional
    public StudentResponse changeStatus(UUID providerId, UUID studentId, StudentStatusRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        StudentEntity s = findStudent(providerId, studentId);
        StudentStatus from = s.getStatus();
        if (from != req.status()) {
            if (req.status() == StudentStatus.PASSIVE) {
                passivate(providerId, s);
            }
            s.setStatus(req.status());
            students.saveAndFlush(s);
            log(providerId, s, ActivityActions.STUDENT_STATUS_CHANGED, Map.of("from", from.name(), "to", req.status().name()));
        }
        return mapper.detail(s, enrolments.findByStudent_IdOrderByStartDateDescIdDesc(s.getId()));
    }

    /** PASSIVE ends every open enrolment. One that an application opened is not ended here (one path: the application's remove). */
    private void passivate(UUID providerId, StudentEntity s) {
        List<CourseEnrolmentEntity> open = enrolments.findByStudent_IdAndEndDateIsNull(s.getId());
        if (open.stream().anyMatch(e -> e.getApplication() != null)) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDENT_HAS_APPLICATION_ENROLMENTS",
                    "This student is in a course through an application. Remove the student from those courses first (application remove), then make the student passive.");
        }
        LocalDate today = StudentRules.today(clock);
        for (CourseEnrolmentEntity e : open) {
            e.setEndDate(today.isBefore(e.getStartDate()) ? e.getStartDate() : today);
            enrolments.saveAndFlush(e);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("courseId", e.getCourse().getId());
            details.put("reason", "STUDENT_PASSIVE");
            log(providerId, s, ActivityActions.STUDENT_ENROLMENT_ENDED, details);
        }
    }

    @Override
    @Transactional
    public void delete(UUID providerId, UUID studentId) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        StudentEntity s = findStudent(providerId, studentId);
        if (s.isAppliedViaApp()) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDENT_FROM_APPLICATION",
                    "This student came from an application and cannot be deleted. Make the student passive instead.");
        }
        if (s.getSource() != StudentSource.MANUAL) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDENT_NOT_MANUAL", "Only a student the kurum added by hand can be deleted. Make the student passive instead.");
        }
        UUID subject = s.getLinkedAccount() == null ? null : s.getLinkedAccount().getId();
        // Equipment out on loan cannot vanish with the student: it has to be taken back first (doc 34). Given-away and returned loans go with the student.
        if (equipmentLoans.countOpenOfStudent(studentId) > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDENT_HAS_EQUIPMENT_OUT", "This student still holds equipment. Take it back first.");
        }
        long equipmentLoanRows = equipmentLoans.countByStudent_Id(studentId);
        long duesRecords = dues.countByStudent_Id(studentId); // the aidat records go with the student (cascade); the log says how many
        students.delete(s);
        students.flush();
        Map<String, Object> deleted = new LinkedHashMap<>();
        deleted.put("source", StudentSource.MANUAL.name());
        if (equipmentLoanRows > 0) {
            deleted.put("equipmentLoans", equipmentLoanRows);
        }
        if (duesRecords > 0) {
            deleted.put("duesRecords", duesRecords);
        }
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, subject, ActivityActions.STUDENT_DELETED,
                ActivityActions.TARGET_STUDENT, studentId, deleted);
    }

    // ---------------------------------------------------------------- enrolments

    @Override
    @Transactional
    public EnrolmentResponse enrol(UUID providerId, UUID studentId, EnrolRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        StudentEntity s = findStudent(providerId, studentId);
        if (s.getStatus() != StudentStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDENT_PASSIVE", "A passive student cannot be enrolled. Make the student active first.");
        }
        CourseEntity c = findCourse(providerId, req.courseId());
        requireEnrollable(c);
        LocalDate today = StudentRules.today(clock);
        LocalDate start = req.startDate() == null ? today : req.startDate();
        if (!StudentRules.believable(start) || start.isAfter(today.plusDays(366))) {
            throw bad("INVALID_START_DATE", "The start date is not valid.");
        }
        checkFirstDues(req.firstDuesPeriodStart());
        if (enrolments.findByCourse_IdAndStudent_IdAndEndDateIsNull(c.getId(), s.getId()).isPresent()) {
            throw alreadyEnrolled();
        }
        StudentRules.checkCourseFit(c, s, today);
        // "İndirimli fiyat bu öğrenciye kalsın": the discounted price becomes the personal amount; no active discount = 409, nothing saved.
        boolean keep = Boolean.TRUE.equals(req.keepDiscountedPrice());
        java.math.BigDecimal personal = keep ? DuesRules.keptDiscountedPrice(c, today) : null;
        requireRoom(c);
        CourseEnrolmentEntity e;
        try {
            e = open(s, c, start, req.firstDuesPeriodStart(), personal);
        } catch (DataIntegrityViolationException ex) {
            throw alreadyEnrolled(); // two requests racing past the check: the partial unique index is the last guard
        }
        Map<String, Object> enrolled = enrolledDetails(c);
        if (keep) {
            enrolled.put("keptDiscountedPrice", true);
        }
        log(providerId, s, ActivityActions.STUDENT_ENROLLED, enrolled);
        return mapper.enrolment(e);
    }

    @Override
    @Transactional
    public EnrolmentResponse endEnrolment(UUID providerId, UUID studentId, UUID enrolmentId, EndEnrolmentRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        StudentEntity s = findStudent(providerId, studentId);
        CourseEnrolmentEntity e = findEnrolment(s, enrolmentId);
        if (!e.isOpen()) {
            throw new ApiException(HttpStatus.CONFLICT, "ENROLMENT_ALREADY_ENDED", "This enrolment has already ended.");
        }
        if (e.getApplication() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "ENROLMENT_FROM_APPLICATION",
                    "This student is in the course through an application. Remove the student from the course in the applications (remove).");
        }
        LocalDate today = StudentRules.today(clock);
        LocalDate end = req == null || req.endDate() == null ? today : req.endDate();
        if (end.isBefore(e.getStartDate()) || end.isAfter(today)) {
            throw bad("INVALID_END_DATE", "The end date cannot be before the start date or in the future.");
        }
        e.setEndDate(end);
        enrolments.saveAndFlush(e);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", e.getCourse().getId());
        details.put("reason", "KURUM");
        log(providerId, s, ActivityActions.STUDENT_ENROLMENT_ENDED, details);
        return mapper.enrolment(e);
    }

    @Override
    @Transactional
    public EnrolmentResponse updateEnrolment(UUID providerId, UUID studentId, UUID enrolmentId, EnrolmentUpdateRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        StudentEntity s = findStudent(providerId, studentId);
        CourseEnrolmentEntity e = findEnrolment(s, enrolmentId);
        LocalDate today = StudentRules.today(clock);
        if (!StudentRules.believable(req.startDate()) || req.startDate().isAfter(today.plusDays(366))
                || e.getEndDate() != null && req.startDate().isAfter(e.getEndDate())) {
            throw bad("INVALID_START_DATE", "The start date is not valid.");
        }
        checkFirstDues(req.firstDuesPeriodStart());
        if (req.personalAmount() != null && Boolean.TRUE.equals(e.getCourse().getFree())) {
            throw bad("PERSONAL_AMOUNT_ON_FREE_COURSE", "A free course has no aidat, so a student cannot have a personal amount.");
        }
        List<String> changed = new ArrayList<>();
        if (!req.startDate().equals(e.getStartDate())) {
            changed.add("startDate");
        }
        if (!Objects.equals(req.firstDuesPeriodStart(), e.getFirstDuesPeriodStart())) {
            changed.add("firstDuesPeriodStart");
        }
        if (!sameAmount(req.personalAmount(), e.getPersonalAmount())) {
            changed.add("personalAmount"); // the name only; the amounts are in the aidat records
        }
        e.setStartDate(req.startDate());
        e.setFirstDuesPeriodStart(req.firstDuesPeriodStart());
        e.setPersonalAmount(req.personalAmount() == null ? null : req.personalAmount().setScale(2, java.math.RoundingMode.HALF_UP));
        enrolments.saveAndFlush(e);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", e.getCourse().getId());
        details.put("fields", changed);
        log(providerId, s, ActivityActions.STUDENT_ENROLMENT_UPDATED, details);
        return mapper.enrolment(e);
    }

    // ---------------------------------------------------------------- helpers

    private CourseEnrolmentEntity open(StudentEntity s, CourseEntity c, LocalDate start, LocalDate firstDues, java.math.BigDecimal personalAmount) {
        CourseEnrolmentEntity e = new CourseEnrolmentEntity();
        e.setCourse(c);
        e.setStudent(s);
        e.setStartDate(start);
        e.setSource(StudentSource.MANUAL);
        e.setFirstDuesPeriodStart(firstDues);
        e.setPersonalAmount(personalAmount);
        return enrolments.saveAndFlush(e);
    }

    private static Map<String, Object> enrolledDetails(CourseEntity c) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", c.getId());
        details.put("source", StudentSource.MANUAL.name());
        return details;
    }

    private static void checkFirstDues(LocalDate firstDues) {
        if (firstDues != null && !StudentRules.believable(firstDues)) {
            throw bad("INVALID_FIRST_DUES_PERIOD", "The first dues period is not valid.");
        }
    }

    private static boolean sameAmount(java.math.BigDecimal a, java.math.BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private static ApiException alreadyEnrolled() {
        return new ApiException(HttpStatus.CONFLICT, "ALREADY_ENROLLED", "The student is already enrolled in this course.");
    }

    private static void requireEnrollable(CourseEntity c) {
        if (c.getStatus() == CourseStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "An archived course takes no new students.");
        }
    }

    /**
     * The open enrolments are the places taken (decision Q-B: students the kurum adds count like accepted applications). The course row
     * is locked first, so two requests cannot both take the last place. No capacity set = no limit.
     */
    private void requireRoom(CourseEntity c) {
        if (c.getCapacity() == null) {
            return;
        }
        em.lock(c, LockModeType.PESSIMISTIC_WRITE);
        if (enrolments.countByCourse_IdAndEndDateIsNull(c.getId()) >= c.getCapacity()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_FULL", "This course has no free places (capacity " + c.getCapacity() + ").");
        }
    }

    private StudentEntity findStudent(UUID providerId, UUID studentId) {
        return students.findByIdAndProvider_Id(studentId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Student not found."));
    }

    private CourseEntity findCourse(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    private CourseEnrolmentEntity findEnrolment(StudentEntity s, UUID enrolmentId) {
        return enrolments.findByIdAndStudent_Id(enrolmentId, s.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ENROLMENT_NOT_FOUND", "Enrolment not found."));
    }

    private void log(UUID providerId, StudentEntity s, String action, Map<String, Object> details) {
        UUID subject = s.getLinkedAccount() == null ? null : s.getLinkedAccount().getId();
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, subject, action, ActivityActions.TARGET_STUDENT, s.getId(), details);
    }

    /** The editable values by field name, to find which fields changed (the values themselves are never logged). */
    private static Map<String, Object> fields(StudentEntity s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", s.getFirstName());
        m.put("lastName", s.getLastName());
        m.put("birthDate", s.getBirthDate());
        m.put("gender", s.getGender());
        m.put("schoolGrade", s.getSchoolGrade());
        m.put("guardianFirstName", s.getGuardianFirstName());
        m.put("guardianLastName", s.getGuardianLastName());
        m.put("guardianPhone", s.getGuardianPhone());
        m.put("guardianEmail", s.getGuardianEmail());
        m.put("guardianRelationship", s.getGuardianRelationship());
        m.put("studentPhone", s.getStudentPhone());
        m.put("studentEmail", s.getStudentEmail());
        m.put("note", s.getNote());
        return m;
    }
}
