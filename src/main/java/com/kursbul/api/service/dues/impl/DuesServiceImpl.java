package com.kursbul.api.service.dues.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.dues.DuesBulkRequest;
import com.kursbul.api.dto.dues.DuesBulkResponse;
import com.kursbul.api.dto.dues.DuesCancelRequest;
import com.kursbul.api.dto.dues.DuesCorrectRequest;
import com.kursbul.api.dto.dues.DuesCourseResponse;
import com.kursbul.api.dto.dues.DuesMultiPeriodRequest;
import com.kursbul.api.dto.dues.DuesNotRecordedResponse;
import com.kursbul.api.dto.dues.DuesRecordPageResponse;
import com.kursbul.api.dto.dues.DuesRecordRequest;
import com.kursbul.api.dto.dues.DuesRecordResponse;
import com.kursbul.api.dto.dues.DuesRecordSort;
import com.kursbul.api.dto.dues.DuesStatusPageResponse;
import com.kursbul.api.dto.dues.DuesStatusResponse;
import com.kursbul.api.dto.dues.DuesStatusSort;
import com.kursbul.api.dto.dues.DuesStudentsResponse;
import com.kursbul.api.dto.dues.DuesTotalsResponse;
import com.kursbul.api.dto.dues.DuesWindowResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.entity.dues.enums.DuesSkipReason;
import com.kursbul.api.entity.dues.enums.DuesStatus;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.entity.student.enums.StudentStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.dues.DuesMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.attendance.AttendanceEntryRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.dues.DuesPaymentRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.dues.DuesService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.SortSupport;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.dues.DuesRules.Seat;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.dues.DuesRules.Window;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dues records of a provider (doc 33). The controller lets in the provider's managers only; this class loads every course together with the
 * provider id of the path and every record together with its course, gates the writes with {@code DUES}, locks the course row while it records (so
 * two requests cannot both pass the duplicate check), and keeps the period rules in {@link DuesRules}.
 */
@Service
public class DuesServiceImpl implements DuesService {

    private static final String CURRENCY = "TRY";
    /** The payment entry screen shows a student's periods this many months back and ahead (a whole year can be paid in advance). */
    private static final int STUDENT_MONTHS_BACK = 24;
    private static final int STUDENT_MONTHS_AHEAD = 11;

    private final DuesPaymentRepository payments;
    private final CourseEnrolmentRepository enrolments;
    private final StudentRepository students;
    private final CourseRepository courses;
    private final AccountRepository accounts;
    private final AttendanceEntryRepository attendance;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final DuesMapper mapper;
    private final ActivityLogService activity;
    private final Clock clock;
    private final EntityManager em;

    public DuesServiceImpl(DuesPaymentRepository payments, CourseEnrolmentRepository enrolments, StudentRepository students, CourseRepository courses,
                           AccountRepository accounts, AttendanceEntryRepository attendance, ProviderAccess access, EntitlementService entitlements, DuesMapper mapper,
                           ActivityLogService activity, Clock clock, EntityManager em) {
        this.payments = payments;
        this.enrolments = enrolments;
        this.students = students;
        this.courses = courses;
        this.accounts = accounts;
        this.attendance = attendance;
        this.access = access;
        this.entitlements = entitlements;
        this.mapper = mapper;
        this.activity = activity;
        this.clock = clock;
        this.em = em;
    }

    // ---------------------------------------------------------------- reads (never gated)

    @Override
    @Transactional(readOnly = true)
    public DuesCourseResponse list(UUID providerId, UUID courseId, LocalDate period, LocalDate periodEnd) {
        access.load(providerId);
        CourseEntity course = findCourse(providerId, courseId);
        if (!DuesRules.hasDues(course)) {
            return listOfFreeCourse(course, period); // old records stay readable; only new records are refused (record, bulk, multi-period)
        }
        BillingPeriod billing = course.getBillingPeriod();
        LocalDate today = today();
        LocalDate ref = billing == BillingPeriod.ONE_TIME ? today : period == null ? today : period;
        DuesRules.checkPeriod(billing, ref, today);
        LocalDate reference = billing == BillingPeriod.MONTHLY ? ref.withDayOfMonth(1) : ref;
        LocalDate termEnd = DuesRules.termEnd(billing, reference, periodEnd);

        LocalDate[] range = DuesRules.recordRange(billing, reference);
        List<DuesPaymentEntity> records = termEnd == null ? payments.findInRange(courseId, billing, range[0], range[1]) : payments.findTerms(courseId, reference, termEnd);
        Set<UUID> paid = records.stream().filter(d -> d.getStatus() == DuesStatus.RECORDED).map(d -> d.getStudent().getId())
                .collect(Collectors.toSet());

        // A superset of the enrolments that may cover the period; the window of each one decides.
        List<CourseEnrolmentEntity> candidates = enrolments.findOverlapping(courseId, (termEnd == null ? reference : termEnd).plusMonths(1).with(TemporalAdjusters.lastDayOfMonth()),
                reference.minusMonths(12));
        Map<UUID, DuesNotRecordedResponse> rows = new LinkedHashMap<>();
        Map<UUID, LocalDate> latestStart = new LinkedHashMap<>();
        for (CourseEnrolmentEntity e : candidates) {
            UUID studentId = e.getStudent().getId();
            if (paid.contains(studentId)) {
                continue;
            }
            Window w = DuesRules.windowOf(billing, reference, termEnd, e);
            if (w == null || !DuesRules.overlaps(e, w)) {
                continue;
            }
            LocalDate seen = latestStart.get(studentId);
            if (seen != null && !e.getStartDate().isAfter(seen)) {
                continue; // the enrolment that started last speaks for the student
            }
            latestStart.put(studentId, e.getStartDate());
            StudentEntity s = e.getStudent();
            rows.put(studentId, new DuesNotRecordedResponse(studentId, s.getFirstName(), s.getLastName(), s.getStatus() == StudentStatus.PASSIVE, e.getId(),
                    billing == BillingPeriod.ONE_TIME ? null : w.start(), billing == BillingPeriod.ONE_TIME ? null : w.end(),
                    DuesRules.prefill(e, course), e.getPersonalAmount()));
        }
        List<DuesNotRecordedResponse> notRecorded = rows.values().stream()
                .sorted(Comparator.comparing((DuesNotRecordedResponse r) -> Text.fold(r.firstName())).thenComparing(r -> Text.fold(r.lastName()))
                        .thenComparing(DuesNotRecordedResponse::firstName).thenComparing(DuesNotRecordedResponse::lastName)
                        .thenComparing(DuesNotRecordedResponse::studentId))
                .toList();

        List<DuesRecordResponse> out = records.stream().map(mapper::record).toList();
        List<DuesPaymentEntity> counted = records.stream().filter(d -> d.getStatus() == DuesStatus.RECORDED).toList();
        BigDecimal total = counted.stream().map(DuesPaymentEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new DuesCourseResponse(courseId, billing, course.getPriceAmount(), CURRENCY, reference, out, notRecorded, counted.size(), total, false,
                mapper.reminder(course));
    }

    @Override
    @Transactional(readOnly = true)
    public DuesStudentsResponse students(UUID providerId, UUID courseId, LocalDate period, LocalDate periodEnd) {
        access.load(providerId);
        CourseEntity course = findCourse(providerId, courseId);
        LocalDate today = today();
        if (!DuesRules.hasDues(course)) {
            return new DuesStudentsResponse(courseId, null, null, CURRENCY, today, true, mapper.reminder(course), DuesWindowResponse.of(course), List.of());
        }
        BillingPeriod billing = course.getBillingPeriod();
        boolean calendar = billing == BillingPeriod.MONTHLY || billing == BillingPeriod.YEARLY;
        LocalDate chosen = calendar || billing == BillingPeriod.ONE_TIME || period == null ? today : period;
        DuesRules.checkPeriod(billing, chosen, today);
        LocalDate termEnd = DuesRules.termEnd(billing, chosen, periodEnd);
        LocalDate month = today.withDayOfMonth(1);
        LocalDate lo = calendar ? month.minusMonths(STUDENT_MONTHS_BACK) : chosen;
        LocalDate hi = calendar ? month.plusMonths(STUDENT_MONTHS_AHEAD) : chosen;

        Map<UUID, List<CourseEnrolmentEntity>> byStudent = new LinkedHashMap<>();
        // Lessons: also who was there during the past lessons that can still be unpaid.
        LessonBook book = billing == BillingPeriod.PER_SESSION ? lessonBook(providerId, today) : null;
        LocalDate since = book == null ? lo : earlier(lo, today.minusMonths(DuesRules.LESSON_MONTHS_BACK));
        LocalDate until = (termEnd == null ? hi : termEnd).with(TemporalAdjusters.lastDayOfMonth());
        for (CourseEnrolmentEntity e : enrolments.findOverlapping(courseId, book != null && until.isBefore(today) ? today : until, since)) {
            byStudent.computeIfAbsent(e.getStudent().getId(), k -> new ArrayList<>()).add(e);
        }
        Map<UUID, List<DuesPaymentEntity>> paid = payments.findAllOfCourse(courseId).stream()
                .filter(d -> d.getStatus() == DuesStatus.RECORDED && d.getBillingPeriod() == billing)
                .collect(Collectors.groupingBy(d -> d.getStudent().getId()));

        List<DuesStudentsResponse.Student> out = new ArrayList<>();
        for (List<CourseEnrolmentEntity> own : byStudent.values()) {
            CourseEnrolmentEntity latest = own.stream().max(Comparator.comparing(CourseEnrolmentEntity::getStartDate)).orElseThrow();
            StudentEntity s = latest.getStudent();
            List<DuesStudentsResponse.Period> periods = periodsOf(billing, own, paid.getOrDefault(s.getId(), List.of()), lo, hi, termEnd, book);
            if (periods.isEmpty()) {
                continue; // the first aidat period is further ahead than the screen looks
            }
            out.add(new DuesStudentsResponse.Student(s.getId(), s.getFirstName(), s.getLastName(), s.getStatus() == StudentStatus.PASSIVE,
                    DuesRules.prefill(latest, course), latest.getPersonalAmount(), periods));
        }
        out.sort(Comparator.comparing((DuesStudentsResponse.Student r) -> Text.fold(r.firstName())).thenComparing(r -> Text.fold(r.lastName()))
                .thenComparing(DuesStudentsResponse.Student::studentId));
        return new DuesStudentsResponse(courseId, billing, course.getPriceAmount(), CURRENCY, today, false, mapper.reminder(course), DuesWindowResponse.of(course),
                out);
    }

    /** The periods of one student, oldest first: every period an enrolment covers between {@code lo} and {@code hi}, and every record from {@code lo} on. */
    private static List<DuesStudentsResponse.Period> periodsOf(BillingPeriod billing, List<CourseEnrolmentEntity> own, List<DuesPaymentEntity> paid,
                                                               LocalDate lo, LocalDate hi, LocalDate termEnd, LessonBook book) {
        if (billing == BillingPeriod.ONE_TIME) {
            return List.of(new DuesStudentsResponse.Period(null, null, paid.isEmpty() ? null : paidOf(paid.get(0))));
        }
        boolean calendar = billing == BillingPeriod.MONTHLY || billing == BillingPeriod.YEARLY;
        java.util.TreeMap<LocalDate, DuesStudentsResponse.Period> found = new java.util.TreeMap<>();
        for (DuesPaymentEntity d : paid) {
            if (!calendar || !DuesRules.periodEnd(d).isBefore(lo)) {
                found.put(d.getPeriodStart(), new DuesStudentsResponse.Period(d.getPeriodStart(), DuesRules.periodEnd(d), paidOf(d)));
            }
        }
        for (CourseEnrolmentEntity e : own) {
            for (LocalDate ref = lo; !ref.isAfter(hi); ref = ref.plusMonths(1)) {
                Window w = DuesRules.windowOf(billing, ref, termEnd, e);
                if (w == null || !DuesRules.overlaps(e, w)) {
                    continue;
                }
                // The rule of a new record: yearly periods and terms may not overlap a recorded one.
                boolean taken = found.values().stream().anyMatch(p -> p.start().equals(w.start())
                        || p.paid() != null && !p.start().isAfter(w.end()) && !p.end().isBefore(w.start()));
                if (!taken) {
                    found.put(w.start(), new DuesStudentsResponse.Period(w.start(), w.end(), null));
                }
            }
        }
        if (book != null) {
            own.forEach(e -> book.unpaid(e).forEach(day -> found.putIfAbsent(day, new DuesStudentsResponse.Period(day, day, null))));
        }
        return List.copyOf(found.values());
    }

    private static LocalDate earlier(LocalDate a, LocalDate b) {
        return b.isBefore(a) ? b : a;
    }

    private static DuesStudentsResponse.Paid paidOf(DuesPaymentEntity d) {
        return new DuesStudentsResponse.Paid(d.getId(), d.getAmount(), d.getPaidOn(), d.getPeriodLabel());
    }

    /**
     * The list of a course without a dues period (it became free, doc 33 section 2): its old records, no "not recorded" students (nobody owes anything).
     * With a {@code period} only the records whose own period (by the billing period they were made with) holds that date; without it all records.
     */
    private DuesCourseResponse listOfFreeCourse(CourseEntity course, LocalDate period) {
        List<DuesPaymentEntity> records;
        if (period == null) {
            records = payments.findAllOfCourse(course.getId());
        } else {
            records = payments.findStartingBetween(course.getId(), period.withDayOfMonth(1).minusMonths(11), period).stream()
                    .filter(d -> d.getBillingPeriod() != BillingPeriod.ONE_TIME && !period.isBefore(d.getPeriodStart())
                            && !period.isAfter(DuesRules.periodEnd(d)))
                    .toList();
        }
        List<DuesPaymentEntity> counted = records.stream().filter(d -> d.getStatus() == DuesStatus.RECORDED).toList();
        BigDecimal total = counted.stream().map(DuesPaymentEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new DuesCourseResponse(course.getId(), null, null, CURRENCY, period, records.stream().map(mapper::record).toList(), List.of(), counted.size(),
                total, true, mapper.reminder(course));
    }

    @Override
    @Transactional(readOnly = true)
    public DuesRecordResponse get(UUID providerId, UUID courseId, UUID duesId) {
        access.load(providerId);
        findCourse(providerId, courseId);
        return mapper.record(findRecord(providerId, courseId, duesId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<DuesRecordResponse> studentHistory(UUID providerId, UUID studentId, int page, int size) {
        access.load(providerId);
        students.findByIdAndProvider_Id(studentId, providerId).orElseThrow(DuesServiceImpl::studentNotFound);
        Page<DuesPaymentEntity> result = payments.findHistory(studentId, providerId, PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("periodStart"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        return PageResponse.of(result, mapper::record);
    }

    @Override
    @Transactional(readOnly = true)
    public DuesTotalsResponse totals(UUID providerId, UUID courseId, LocalDate from, LocalDate to) {
        access.load(providerId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404
        }
        LocalDate last = to == null ? today() : to;
        LocalDate first = from == null ? last.withDayOfYear(1) : from;
        if (first.isAfter(last) || first.isBefore(DuesRules.EARLIEST_DAY)
                || java.time.temporal.ChronoUnit.DAYS.between(first, last) + 1 > DuesRules.MAX_TOTALS_DAYS) {
            throw bad("INVALID_PERIOD", "The range must start before it ends, not before 2000, and be at most " + DuesRules.MAX_TOTALS_DAYS + " days.");
        }
        List<Object[]> found = courseId == null ? payments.totalsOfProvider(providerId, first, last) : payments.totalsOfCourse(courseId, first, last);
        List<DuesTotalsResponse.Row> rows = new ArrayList<>();
        long count = 0;
        BigDecimal sum = BigDecimal.ZERO;
        for (Object[] r : found) {
            BillingPeriod billing = (BillingPeriod) r[0];
            long n = ((Number) r[2]).longValue();
            BigDecimal total = (BigDecimal) r[3];
            rows.add(new DuesTotalsResponse.Row(billing, billing == BillingPeriod.ONE_TIME ? null : (LocalDate) r[1], n, total));
            count += n;
            sum = sum.add(total);
        }
        List<DuesTotalsResponse.CourseRow> perCourse = new ArrayList<>();
        for (Object[] r : payments.totalsPerCourse(providerId, first, last)) {
            UUID id = (UUID) r[0];
            if (courseId == null || courseId.equals(id)) {
                perCourse.add(new DuesTotalsResponse.CourseRow(id, (String) r[1], ((Number) r[2]).longValue(), (BigDecimal) r[3]));
            }
        }
        return new DuesTotalsResponse(first, last, CURRENCY, rows, count, sum, perCourse);
    }

    @Override
    @Transactional(readOnly = true)
    public DuesRecordPageResponse records(UUID providerId, UUID courseId, String q, LocalDate from, LocalDate to, DuesRecordSort sort,
                                          int page, int size) {
        access.load(providerId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw bad("INVALID_PERIOD", "from must not be after to.");
        }
        Specification<DuesPaymentEntity> spec = recordFilter(providerId, courseId, needle(q), from, to, sort);
        Page<DuesPaymentEntity> result = payments.findAll(spec, PageRequest.of(page, size));
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<BigDecimal> sum = cb.createQuery(BigDecimal.class);
        Root<DuesPaymentEntity> d = sum.from(DuesPaymentEntity.class);
        sum.select(cb.sum(d.<BigDecimal>get("amount"))).where(recordPredicates(d, cb, providerId, courseId, needle(q), from, to));
        BigDecimal total = em.createQuery(sum).getSingleResult();
        return new DuesRecordPageResponse(result.getContent().stream().map(mapper::record).toList(), page, size, result.getTotalElements(),
                result.getTotalPages(), total == null ? BigDecimal.ZERO : total, CURRENCY);
    }

    /** The folded LIKE pattern of a name search; null when nothing is searched. */
    private static String needle(String q) {
        return Text.trimToNull(q) == null ? null : "%" + Text.escapeLike(Text.fold(Text.normalizeName(q))) + "%";
    }

    private static Specification<DuesPaymentEntity> recordFilter(UUID providerId, UUID courseId, String needle, LocalDate from, LocalDate to,
                                                                 DuesRecordSort sort) {
        return (root, query, cb) -> {
            if (SortSupport.isRowQuery(query)) {
                for (String name : List.of("student", "course", "recordedBy", "updatedBy", "cancelledBy")) {
                    root.fetch(name, JoinType.LEFT); // the answer shows their names: one query, not one per row
                }
                query.orderBy(recordOrder(sort, root, cb));
            }
            return cb.and(recordPredicates(root, cb, providerId, courseId, needle, from, to));
        };
    }

    private static Predicate[] recordPredicates(Root<DuesPaymentEntity> root, CriteriaBuilder cb, UUID providerId, UUID courseId, String needle,
                                                LocalDate from, LocalDate to) {
        List<Predicate> p = new ArrayList<>();
        p.add(cb.equal(root.get("course").get("provider").get("id"), providerId));
        p.add(cb.equal(root.get("status"), DuesStatus.RECORDED));
        if (courseId != null) {
            p.add(cb.equal(root.get("course").get("id"), courseId));
        }
        if (from != null) {
            p.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("paidOn"), from));
        }
        if (to != null) {
            p.add(cb.lessThanOrEqualTo(root.<LocalDate>get("paidOn"), to));
        }
        if (needle != null) {
            Path<Object> student = root.get("student");
            Expression<String> full = cb.concat(cb.concat(student.<String>get("firstName"), " "), student.<String>get("lastName"));
            p.add(cb.like(SortSupport.fold(cb, full), needle, '\\'));
        }
        return p.toArray(new Predicate[0]);
    }

    /** The fixed whitelist; the last orders are tie breakers so a page never repeats or skips a row. A one-time record has no period: last both ways. */
    private static List<Order> recordOrder(DuesRecordSort sort, Root<DuesPaymentEntity> root, CriteriaBuilder cb) {
        DuesRecordSort s = sort == null ? DuesRecordSort.PAID_ON_DESC : sort;
        Path<Object> student = root.get("student");
        Order noPeriodLast = cb.asc(cb.selectCase().when(cb.equal(root.get("billingPeriod"), BillingPeriod.ONE_TIME), 1).otherwise(0));
        List<Order> period = List.of(noPeriodLast, cb.desc(root.get("periodStart")));
        Order paidOn = SortSupport.order(cb, root.get("paidOn"), s == DuesRecordSort.PAID_ON_ASC);
        List<Order> name = List.of(SortSupport.order(cb, SortSupport.fold(cb, student.get("firstName")), s != DuesRecordSort.NAME_DESC),
                SortSupport.order(cb, SortSupport.fold(cb, student.get("lastName")), s != DuesRecordSort.NAME_DESC));
        List<Order> orders = new ArrayList<>();
        switch (s) {
            case PAID_ON_ASC, PAID_ON_DESC -> {
                orders.add(paidOn);
                orders.addAll(name);
                orders.addAll(period);
            }
            case AMOUNT_ASC, AMOUNT_DESC -> {
                orders.add(SortSupport.order(cb, root.get("amount"), s == DuesRecordSort.AMOUNT_ASC));
                orders.add(paidOn);
                orders.addAll(name);
                orders.addAll(period);
            }
            case NAME_ASC, NAME_DESC -> {
                orders.addAll(name);
                orders.add(paidOn);
                orders.addAll(period);
            }
        }
        orders.add(cb.asc(root.get("id")));
        return orders;
    }

    @Override
    @Transactional(readOnly = true)
    public DuesStatusPageResponse status(UUID providerId, UUID courseId, String q, boolean overdueOnly, DuesStatusSort sort, int page, int size) {
        access.load(providerId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404
        }
        String name = Text.trimToNull(q) == null ? null : Text.fold(Text.normalizeName(q));
        LocalDate today = today();
        // One enrolment per student and course: the one that started last (the same choice as "not recorded").
        Map<String, CourseEnrolmentEntity> latest = new LinkedHashMap<>();
        for (CourseEnrolmentEntity e : payments.openEnrolmentsOfProvider(providerId, today)) {
            if (!DuesRules.hasDues(e.getCourse()) || courseId != null && !courseId.equals(e.getCourse().getId())) {
                continue;
            }
            if (name != null && !Text.fold(e.getStudent().getFirstName() + " " + e.getStudent().getLastName()).contains(name)) {
                continue;
            }
            latest.merge(key(e.getCourse().getId(), e.getStudent().getId()), e, (a, b) -> b.getStartDate().isAfter(a.getStartDate()) ? b : a);
        }
        Map<String, LocalDate[]> lastPaid = new HashMap<>(); // {latest period start, latest payment date, latest term end}
        for (Object[] r : payments.lastPaidOfProvider(providerId)) {
            lastPaid.put(key((UUID) r[0], (UUID) r[1]), new LocalDate[] {(LocalDate) r[2], (LocalDate) r[3], (LocalDate) r[4]});
        }
        Map<BillingPeriod, Set<String>> covered = new HashMap<>(); // students whose period of today is recorded, per billing period
        for (BillingPeriod billing : latest.values().stream().map(e -> e.getCourse().getBillingPeriod()).collect(Collectors.toSet())) {
            if (billing == BillingPeriod.PER_TERM || billing == BillingPeriod.PER_SESSION) {
                continue; // no calendar period; a term is looked up in lastPaid below
            }
            LocalDate[] range = DuesRules.recordRange(billing, today);
            Set<String> keys = new HashSet<>();
            for (Object[] r : payments.recordedPairs(providerId, billing, range[0], range[1])) {
                keys.add(key((UUID) r[0], (UUID) r[1]));
            }
            covered.put(billing, keys);
        }

        LessonBook book = latest.values().stream().anyMatch(e -> e.getCourse().getBillingPeriod() == BillingPeriod.PER_SESSION) ? lessonBook(providerId, today) : null;

        List<DuesStatusResponse> rows = new ArrayList<>();
        for (CourseEnrolmentEntity e : latest.values()) {
            CourseEntity c = e.getCourse();
            StudentEntity s = e.getStudent();
            BillingPeriod billing = c.getBillingPeriod();
            String k = key(c.getId(), s.getId());
            LocalDate[] paid = lastPaid.get(k);
            boolean hasOneTime = billing == BillingPeriod.ONE_TIME;
            LocalDate lastStart = paid == null || hasOneTime ? null : paid[0];
            LocalDate paidUntil = lastStart == null ? null : billing == BillingPeriod.PER_TERM ? paid[2] : DuesRules.periodEnd(billing, lastStart);
            Window current = billing == BillingPeriod.MONTHLY || billing == BillingPeriod.YEARLY ? DuesRules.windowOf(billing, today, e) : null;
            boolean isCovered = covered.getOrDefault(billing, Set.of()).contains(k);
            List<LocalDate> lessons = billing == BillingPeriod.PER_SESSION ? book.unpaid(e) : List.of();
            boolean overdue = switch (billing) {
                case MONTHLY, YEARLY -> current != null && !isCovered;
                case ONE_TIME -> !isCovered && (c.getDuesWindowStart() == null || !today.isBefore(c.getDuesWindowStart()));
                case PER_TERM -> paidUntil == null || paidUntil.isBefore(e.getStartDate()); // nothing recorded for this enrolment
                case PER_SESSION -> !lessons.isEmpty();
            };
            BigDecimal amount = DuesRules.prefill(e, c);
            LocalDate dueOn = DuesRules.dueDay(c, billing, current == null ? null : current.start());
            if (overdueOnly && !overdue) {
                continue;
            }
            rows.add(new DuesStatusResponse(c.getId(), c.getName(), billing, s.getId(), s.getFirstName(), s.getLastName(), e.getId(),
                    current == null ? null : current.start(), current == null ? null : current.end(), lastStart, paidUntil, paid == null ? null : paid[1], overdue,
                    dueOn, overdue && dueOn != null && today.isAfter(dueOn), amount,
                    billing == BillingPeriod.PER_SESSION ? lessons.size() : null, lessons.isEmpty() ? null : lessons.get(0),
                    overdue ? amount.multiply(BigDecimal.valueOf(Math.max(1, lessons.size()))) : null));
        }
        rows.sort(statusOrder(sort));
        int from = (int) Math.min((long) page * size, rows.size());
        int to = Math.min(from + size, rows.size());
        List<DuesStatusResponse> open = rows.stream().filter(DuesStatusResponse::overdue).toList();
        return new DuesStatusPageResponse(rows.subList(from, to), page, size, rows.size(), (int) Math.ceil(rows.size() / (double) size),
                open.stream().map(DuesStatusResponse::studentId).distinct().count(),
                open.stream().map(DuesStatusResponse::openAmount).reduce(BigDecimal.ZERO, BigDecimal::add), CURRENCY);
    }

    /** The fixed whitelist of the paid-until view; every order ends in course and student id, so a page never repeats or skips a row. */
    private static Comparator<DuesStatusResponse> statusOrder(DuesStatusSort sort) {
        Comparator<DuesStatusResponse> course = Comparator.comparing((DuesStatusResponse r) -> Text.fold(r.courseName())).thenComparing(DuesStatusResponse::courseId);
        Comparator<DuesStatusResponse> student = Comparator.comparing((DuesStatusResponse r) -> Text.fold(r.firstName())).thenComparing(r -> Text.fold(r.lastName()))
                .thenComparing(DuesStatusResponse::firstName).thenComparing(DuesStatusResponse::lastName).thenComparing(DuesStatusResponse::studentId);
        return switch (sort == null ? DuesStatusSort.COURSE_ASC : sort) {
            case COURSE_ASC -> course.thenComparing(student);
            case COURSE_DESC -> course.reversed().thenComparing(student);
            case NAME_ASC -> student.thenComparing(course);
            case NAME_DESC -> student.reversed().thenComparing(course);
            case PAID_UNTIL_ASC -> paidUntil(Comparator.naturalOrder()).thenComparing(student).thenComparing(course);
            case PAID_UNTIL_DESC -> paidUntil(Comparator.reverseOrder()).thenComparing(student).thenComparing(course);
            case AMOUNT_ASC -> Comparator.comparing(DuesServiceImpl::shownAmount).thenComparing(student).thenComparing(course);
            case AMOUNT_DESC -> Comparator.comparing(DuesServiceImpl::shownAmount).reversed().thenComparing(student).thenComparing(course);
        };
    }

    /** What is open, else what one record would be. */
    private static BigDecimal shownAmount(DuesStatusResponse r) {
        return r.openAmount() != null ? r.openAmount() : r.amount();
    }

    /** What is needed to tell the unpaid lessons of every student in the provider's PER_SESSION courses, read once. */
    private record LessonBook(Map<Seat, Set<LocalDate>> recorded, Map<Seat, Map<LocalDate, Boolean>> marks, LocalDate today) {

        List<LocalDate> unpaid(CourseEnrolmentEntity e) {
            Seat seat = new Seat(e.getCourse().getId(), e.getStudent().getId());
            return DuesRules.unpaidLessons(e, recorded.getOrDefault(seat, Set.of()), marks.getOrDefault(seat, Map.of()), today);
        }
    }

    private LessonBook lessonBook(UUID providerId, LocalDate today) {
        LocalDate lo = today.minusMonths(DuesRules.LESSON_MONTHS_BACK);
        Map<Seat, Set<LocalDate>> recorded = new HashMap<>();
        for (Object[] r : payments.recordedLessons(providerId, lo)) {
            recorded.computeIfAbsent(new Seat((UUID) r[0], (UUID) r[1]), k -> new HashSet<>()).add((LocalDate) r[2]);
        }
        Map<Seat, Map<LocalDate, Boolean>> marks = new HashMap<>();
        for (Object[] r : attendance.lessonMarksOfProvider(providerId, lo.atStartOfDay(DuesRules.ZONE).toInstant())) {
            marks.computeIfAbsent(new Seat((UUID) r[0], (UUID) r[1]), k -> new HashMap<>())
                    .merge(((Instant) r[2]).atZone(DuesRules.ZONE).toLocalDate(), (Boolean) r[3], Boolean::logicalOr);
        }
        return new LessonBook(recorded, marks, today);
    }

    private static Comparator<DuesStatusResponse> paidUntil(Comparator<LocalDate> days) {
        return Comparator.comparing(DuesStatusResponse::paidUntil, Comparator.nullsLast(days));
    }

    private static String key(UUID courseId, UUID studentId) {
        return courseId + ":" + studentId;
    }

    // ---------------------------------------------------------------- writes (DUES)

    @Override
    @Transactional
    public DuesRecordResponse record(UUID providerId, UUID courseId, DuesRecordRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = lockCourse(providerId, courseId);
        requireDues(course);
        LocalDate today = today();
        StudentEntity student = students.findByIdAndProvider_Id(req.studentId(), providerId).orElseThrow(DuesServiceImpl::notEnrolled);
        List<CourseEnrolmentEntity> own = enrolments.findOfStudents(courseId, List.of(student.getId()));
        LocalDate paidOn = paidOn(req.paidOn(), today);
        LocalDate start = resolveStart(course.getBillingPeriod(), req.period(), own);
        DuesPaymentEntity d = make(course, student, own, start, DuesRules.termEnd(course.getBillingPeriod(), start, req.periodEnd()), label(course, req.periodLabel()),
                req.amount(), paidOn, req.note(), today);
        flush(d);
        log(providerId, d, "SINGLE");
        return mapper.record(d);
    }

    @Override
    @Transactional
    public DuesBulkResponse bulk(UUID providerId, UUID courseId, DuesBulkRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = lockCourse(providerId, courseId);
        requireDues(course);
        LocalDate today = today();
        LocalDate paidOn = paidOn(req.paidOn(), today);
        Set<UUID> ids = new LinkedHashSet<>();
        for (UUID id : req.studentIds()) {
            if (!ids.add(id)) {
                throw bad("DUES_DUPLICATE_STUDENT", "A student is listed twice.");
            }
        }
        Map<UUID, StudentEntity> found = students.findAllById(ids).stream().filter(s -> s.getProvider().getId().equals(providerId))
                .collect(Collectors.toMap(StudentEntity::getId, s -> s));
        if (found.size() != ids.size()) {
            throw notEnrolled(); // an unknown student or one of another kurum: the same answer as a student that is not enrolled
        }
        Map<UUID, List<CourseEnrolmentEntity>> byStudent = enrolments.findOfStudents(courseId, ids).stream()
                .collect(Collectors.groupingBy(e -> e.getStudent().getId()));
        List<StudentEntity> ordered = found.values().stream().sorted(AttendanceRules.BY_NAME).toList();
        String label = label(course, req.periodLabel());

        List<DuesPaymentEntity> made = new ArrayList<>();
        List<DuesBulkResponse.Skipped> skipped = new ArrayList<>();
        for (StudentEntity s : ordered) {
            List<CourseEnrolmentEntity> own = byStudent.getOrDefault(s.getId(), List.of());
            LocalDate start = resolveStart(course.getBillingPeriod(), req.period(), own);
            DuesRules.checkPeriod(course.getBillingPeriod(), start, today);
            LocalDate end = DuesRules.termEnd(course.getBillingPeriod(), start, req.periodEnd());
            if (alreadyRecorded(courseId, s.getId(), course.getBillingPeriod(), start, end)) {
                skipped.add(new DuesBulkResponse.Skipped(s.getId(), s.getFirstName(), s.getLastName(), DuesSkipReason.ALREADY_RECORDED));
                continue;
            }
            made.add(make(course, s, own, start, end, label, null, paidOn, req.note(), today));
        }
        made.forEach(this::flush);
        made.forEach(d -> log(providerId, d, "BULK"));
        return new DuesBulkResponse(made.stream().map(mapper::record).toList(), skipped);
    }

    @Override
    @Transactional
    public List<DuesRecordResponse> multiPeriod(UUID providerId, UUID courseId, DuesMultiPeriodRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = lockCourse(providerId, courseId);
        requireDues(course);
        BillingPeriod billing = course.getBillingPeriod();
        if (billing == BillingPeriod.ONE_TIME) {
            throw bad("DUES_PERIOD_INVALID", "A one-time course has a single period: record it with a normal record.");
        }
        LocalDate today = today();
        StudentEntity student = students.findByIdAndProvider_Id(req.studentId(), providerId).orElseThrow(DuesServiceImpl::notEnrolled);
        List<CourseEnrolmentEntity> own = enrolments.findOfStudents(courseId, List.of(student.getId()));
        LocalDate paidOn = paidOn(req.paidOn(), today);

        if (req.periodLabels() != null && req.periodLabels().size() != req.periods().size()) {
            throw bad("VALIDATION_FAILED", "periodLabels must have one entry (may be empty) for every period, in the same order.");
        }
        if (req.periodEnds() != null && req.periodEnds().size() != req.periods().size()) {
            throw bad("VALIDATION_FAILED", "periodEnds must have one entry (may be empty) for every period, in the same order.");
        }
        List<LocalDate> starts = new ArrayList<>();
        Map<LocalDate, LocalDate> ends = new HashMap<>(); // the last day of each term, when it was sent
        Map<LocalDate, String> labels = new HashMap<>(); // the label of each normalised period start (only a term course keeps it)
        for (int i = 0; i < req.periods().size(); i++) {
            LocalDate start = DuesRules.normalise(billing, req.periods().get(i));
            labels.put(start, label(course, req.periodLabels() == null ? null : req.periodLabels().get(i)));
            ends.put(start, DuesRules.termEnd(billing, start, req.periodEnds() == null ? null : req.periodEnds().get(i)));
            for (LocalDate other : starts) {
                boolean clash = billing == BillingPeriod.YEARLY
                        ? java.time.temporal.ChronoUnit.MONTHS.between(other.isBefore(start) ? other : start, other.isBefore(start) ? start : other) < 12
                        : !other.isAfter(ends.get(start) == null ? start : ends.get(start)) && !start.isAfter(ends.get(other) == null ? other : ends.get(other));
                if (clash) {
                    throw bad("DUES_DUPLICATE_PERIOD", "A period is listed twice (or yearly periods overlap).");
                }
            }
            starts.add(start);
        }
        starts.sort(Comparator.naturalOrder());
        List<DuesPaymentEntity> made = new ArrayList<>();
        for (LocalDate start : starts) {
            made.add(make(course, student, own, start, ends.get(start), labels.get(start), req.amount(), paidOn, req.note(), today));
        }
        made.forEach(this::flush);
        made.forEach(d -> log(providerId, d, "MULTI"));
        return made.stream().map(mapper::record).toList();
    }

    @Override
    @Transactional
    public DuesRecordResponse correct(UUID providerId, UUID courseId, UUID duesId, DuesCorrectRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        findCourse(providerId, courseId);
        DuesPaymentEntity d = findRecord(providerId, courseId, duesId);
        if (d.getStatus() != DuesStatus.RECORDED) {
            throw cancelled();
        }
        if (!req.version().equals(d.getVersion())) {
            throw com.kursbul.api.util.provider.ProviderSupport.staleVersion();
        }
        BigDecimal amount = req.amount().setScale(2, java.math.RoundingMode.HALF_UP);
        LocalDate paidOn = paidOn(req.paidOn(), today());
        String note = Text.trimToNull(req.note());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", courseId);
        details.put("studentId", d.getStudent().getId());
        List<String> fields = new ArrayList<>();
        if (d.getAmount().compareTo(amount) != 0) {
            fields.add("amount");
            details.put("amountFrom", d.getAmount());
            details.put("amountTo", amount);
        }
        if (!d.getPaidOn().equals(paidOn)) {
            fields.add("paidOn");
            details.put("paidOnFrom", d.getPaidOn().toString());
            details.put("paidOnTo", paidOn.toString());
        }
        if (!java.util.Objects.equals(d.getNote(), note)) {
            fields.add("note"); // the name of the field only, never the text
        }
        details.put("fields", fields);
        d.setAmount(amount);
        d.setPaidOn(paidOn);
        d.setNote(note);
        d.setDifferentAmountEntered(DuesRules.differs(amount, d.getPrefillAmount()));
        d.setUpdatedBy(accounts.getReferenceById(Caller.accountId()));
        payments.saveAndFlush(d);
        details.put("differentAmountEntered", d.isDifferentAmountEntered());
        if (!fields.isEmpty()) {
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_CORRECTED, ActivityActions.TARGET_DUES,
                    d.getId(), details);
        }
        return mapper.record(d);
    }

    @Override
    @Transactional
    public DuesRecordResponse cancel(UUID providerId, UUID courseId, UUID duesId, DuesCancelRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        findCourse(providerId, courseId);
        DuesPaymentEntity d = findRecord(providerId, courseId, duesId);
        if (d.getStatus() != DuesStatus.RECORDED) {
            throw cancelled();
        }
        if (!req.version().equals(d.getVersion())) {
            throw com.kursbul.api.util.provider.ProviderSupport.staleVersion();
        }
        String reason = Text.trimToNull(req.reason());
        if (reason == null) {
            throw bad("VALIDATION_FAILED", "A reason is required.");
        }
        var me = accounts.getReferenceById(Caller.accountId());
        d.setStatus(DuesStatus.CANCELLED);
        d.setCancelReason(reason);
        d.setCancelledAt(clock.instant());
        d.setCancelledBy(me);
        d.setUpdatedBy(me);
        payments.saveAndFlush(d);
        Map<String, Object> details = baseDetails(d);
        details.put("amount", d.getAmount());
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_CANCELLED, ActivityActions.TARGET_DUES,
                d.getId(), details); // the reason text is not logged
        return mapper.record(d);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Builds one record (not flushed): the period must fit an enrolment of the student, the period must not be recorded yet, the amount is the
     * pre-fill unless another one is given.
     */
    private DuesPaymentEntity make(CourseEntity course, StudentEntity student, List<CourseEnrolmentEntity> own, LocalDate start, LocalDate termEnd, String label,
                                   BigDecimal amount, LocalDate paidOn, String note, LocalDate today) {
        BillingPeriod billing = course.getBillingPeriod();
        DuesRules.checkPeriod(billing, start, today);
        Window w = DuesRules.recordWindow(billing, start, termEnd);
        CourseEnrolmentEntity e = own.stream().filter(x -> DuesRules.overlaps(x, w)).max(Comparator.comparing(CourseEnrolmentEntity::getStartDate)).orElse(null);
        if (e == null) {
            throw notEnrolled();
        }
        if (alreadyRecorded(course.getId(), student.getId(), billing, start, termEnd)) {
            throw alreadyRecordedError();
        }
        BigDecimal prefill = DuesRules.prefill(e, course);
        BigDecimal value = amount == null ? prefill : amount.setScale(2, java.math.RoundingMode.HALF_UP);

        DuesPaymentEntity d = new DuesPaymentEntity();
        d.setCourse(course);
        d.setStudent(student);
        d.setBillingPeriod(billing);
        d.setPeriodStart(start);
        d.setPeriodEnd(termEnd);
        d.setPeriodLabel(label);
        d.setAmount(value);
        d.setPrefillAmount(prefill);
        d.setDifferentAmountEntered(DuesRules.differs(value, prefill));
        d.setPaidOn(paidOn);
        d.setNote(Text.trimToNull(note));
        d.setStatus(DuesStatus.RECORDED);
        var me = accounts.getReferenceById(Caller.accountId());
        d.setRecordedBy(me);
        d.setUpdatedBy(me);
        return d;
    }

    /** A RECORDED record of the student for this period (yearly: any 12 month period that overlaps it; a term: any term that shares a day with it). */
    private boolean alreadyRecorded(UUID courseId, UUID studentId, BillingPeriod billing, LocalDate start, LocalDate termEnd) {
        if (billing == BillingPeriod.PER_TERM) {
            return payments.hasTerm(courseId, studentId, start, termEnd == null ? start : termEnd);
        }
        LocalDate lo = billing == BillingPeriod.YEARLY ? start.minusMonths(11) : start;
        LocalDate hi = billing == BillingPeriod.YEARLY ? start.plusMonths(11) : start;
        return !payments.findRecordedStudentIds(courseId, List.of(studentId), billing, lo, hi).isEmpty();
    }

    private void flush(DuesPaymentEntity d) {
        try {
            payments.saveAndFlush(d);
        } catch (DataIntegrityViolationException ex) {
            throw alreadyRecordedError(); // the unique index is the last guard
        }
    }

    /** The stored period start for a request: the normalised date, or for yearly without a date the first dues month of the latest enrolment. */
    private LocalDate resolveStart(BillingPeriod billing, LocalDate period, List<CourseEnrolmentEntity> own) {
        if (billing == BillingPeriod.ONE_TIME) {
            return DuesRules.ONE_TIME_START;
        }
        if (period != null) {
            return DuesRules.normalise(billing, period);
        }
        if (billing == BillingPeriod.YEARLY && !own.isEmpty()) {
            CourseEnrolmentEntity latest = own.stream().max(Comparator.comparing(CourseEnrolmentEntity::getStartDate)).orElseThrow();
            return DuesRules.normalise(billing, DuesRules.firstPeriodBase(latest));
        }
        if (billing == BillingPeriod.YEARLY) {
            throw notEnrolled();
        }
        throw bad("DUES_PERIOD_REQUIRED", "The period is required for this course.");
    }

    private static String label(CourseEntity course, String label) {
        return course.getBillingPeriod() == BillingPeriod.PER_TERM ? Text.trimToNull(label) : null;
    }

    private static LocalDate paidOn(LocalDate paidOn, LocalDate today) {
        LocalDate v = paidOn == null ? today : paidOn;
        if (v.isBefore(DuesRules.EARLIEST_DAY) || v.isAfter(today)) {
            throw bad("DUES_PAID_ON_INVALID", "The payment date must be after 2000 and not in the future.");
        }
        return v;
    }

    private static void requireDues(CourseEntity course) {
        if (!DuesRules.hasDues(course)) {
            throw DuesRules.courseFree();
        }
    }

    private LocalDate today() {
        return StatsDays.today(clock);
    }

    private CourseEntity findCourse(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    /** The course with a row lock: two requests that record the same period run one after the other. */
    private CourseEntity lockCourse(UUID providerId, UUID courseId) {
        return courses.findOfProviderForUpdate(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    private DuesPaymentEntity findRecord(UUID providerId, UUID courseId, UUID duesId) {
        return payments.findOfCourse(duesId, courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DUES_NOT_FOUND", "Dues record not found."));
    }

    private static ApiException alreadyRecordedError() {
        return new ApiException(HttpStatus.CONFLICT, "DUES_ALREADY_RECORDED", "This period is already recorded for the student. Cancel that record first if it was a mistake.");
    }

    private static ApiException cancelled() {
        return new ApiException(HttpStatus.CONFLICT, "DUES_CANCELLED", "This record is cancelled and cannot be changed. Record the period again.");
    }

    private static ApiException notEnrolled() {
        return bad("STUDENT_NOT_ENROLLED", "The student is not enrolled in this course for that period.");
    }

    private static ApiException studentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Student not found.");
    }

    private Map<String, Object> baseDetails(DuesPaymentEntity d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("courseId", d.getCourse().getId());
        m.put("studentId", d.getStudent().getId());
        m.put("billingPeriod", d.getBillingPeriod().name());
        m.put("periodStart", d.getBillingPeriod() == BillingPeriod.ONE_TIME ? null : d.getPeriodStart().toString());
        return m;
    }

    private void log(UUID providerId, DuesPaymentEntity d, String via) {
        Map<String, Object> m = baseDetails(d);
        m.put("differentAmountEntered", d.isDifferentAmountEntered());
        m.put("via", via);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_RECORDED, ActivityActions.TARGET_DUES, d.getId(), m);
    }
}
