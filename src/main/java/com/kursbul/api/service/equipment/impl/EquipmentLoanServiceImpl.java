package com.kursbul.api.service.equipment.impl;

import static com.kursbul.api.service.equipment.impl.EquipmentServiceImpl.cleanNote;
import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.equipment.EquipmentGiveCourseRequest;
import com.kursbul.api.dto.equipment.EquipmentGiveRequest;
import com.kursbul.api.dto.equipment.EquipmentGiveResponse;
import com.kursbul.api.dto.equipment.EquipmentLoanResponse;
import com.kursbul.api.dto.equipment.EquipmentLoanSort;
import com.kursbul.api.dto.equipment.EquipmentLoanStudentRequest;
import com.kursbul.api.dto.equipment.EquipmentReturnRequest;
import com.kursbul.api.dto.equipment.EquipmentReturnResponse;
import com.kursbul.api.dto.equipment.EquipmentStudentLoansResponse;
import com.kursbul.api.dto.equipment.LoanStatusFilter;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import com.kursbul.api.entity.equipment.enums.ReturnCondition;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.equipment.EquipmentMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.equipment.EquipmentItemRepository;
import com.kursbul.api.repository.equipment.EquipmentLoanRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.equipment.EquipmentLoanService;
import com.kursbul.api.service.equipment.support.EquipmentStock;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.SortSupport;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loans of equipment (doc 34). Every change locks the item row first, so the "available" check and the write cannot be split by another request.
 * Available = total minus what is out on returnable loans. A "Geri alınmayacak" give-out lowers the total (adjustment GIVEN_AWAY, one per loan);
 * a return marked KAYIP lowers it (LOST_ON_RETURN). Student names are in the answers (the kurum's own screen) and never in the log.
 */
@Service
public class EquipmentLoanServiceImpl implements EquipmentLoanService {

    /** The most loans a whole-course give-out may make in one request. */
    static final int MAX_COURSE_STUDENTS = 500;

    private final EquipmentItemRepository items;
    private final EquipmentLoanRepository loans;
    private final StudentRepository students;
    private final CourseRepository courses;
    private final CourseEnrolmentRepository enrolments;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final EquipmentStock stock;
    private final EquipmentMapper mapper;
    private final ActivityLogService activity;
    private final Clock clock;

    public EquipmentLoanServiceImpl(EquipmentItemRepository items, EquipmentLoanRepository loans, StudentRepository students, CourseRepository courses,
                                    CourseEnrolmentRepository enrolments, AccountRepository accounts, ProviderAccess access, EntitlementService entitlements,
                                    EquipmentStock stock, EquipmentMapper mapper, ActivityLogService activity, Clock clock) {
        this.items = items;
        this.loans = loans;
        this.students = students;
        this.courses = courses;
        this.enrolments = enrolments;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.stock = stock;
        this.mapper = mapper;
        this.activity = activity;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- give out

    @Override
    @Transactional
    public EquipmentGiveResponse give(UUID providerId, UUID itemId, EquipmentGiveRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        Set<UUID> ids = new LinkedHashSet<>();
        for (EquipmentLoanStudentRequest s : req.students()) {
            if (!ids.add(s.studentId())) {
                throw bad("EQUIPMENT_DUPLICATE_STUDENT", "A student is listed twice.");
            }
        }
        EquipmentItemEntity item = lock(providerId, itemId);
        Map<UUID, StudentEntity> found = students.findAllById(ids).stream().filter(s -> s.getProvider().getId().equals(providerId))
                .collect(Collectors.toMap(StudentEntity::getId, s -> s));
        if (found.size() != ids.size()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Student not found.");
        }
        List<Share> shares = new ArrayList<>();
        for (EquipmentLoanStudentRequest s : req.students()) {
            shares.add(new Share(found.get(s.studentId()), s.quantity()));
        }
        return giveOut(providerId, item, shares, req.returnable(), req.givenOn(), req.expectedBackOn(), req.note(), "STUDENTS", null);
    }

    @Override
    @Transactional
    public EquipmentGiveResponse giveToCourse(UUID providerId, UUID itemId, EquipmentGiveCourseRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        EquipmentItemEntity item = lock(providerId, itemId);
        courses.findByIdAndProvider_Id(req.courseId(), providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        List<StudentEntity> roster = enrolments.findOpenStudents(req.courseId()).stream().sorted(AttendanceRules.BY_NAME).toList();
        if (roster.isEmpty()) {
            throw bad("EQUIPMENT_COURSE_HAS_NO_STUDENTS", "The course has no student with an open enrolment.");
        }
        if (roster.size() > MAX_COURSE_STUDENTS) {
            throw bad("EQUIPMENT_TOO_MANY_STUDENTS", "The course has more than " + MAX_COURSE_STUDENTS + " students. Give the equipment in several steps.");
        }
        List<Share> shares = roster.stream().map(s -> new Share(s, req.quantity())).toList();
        return giveOut(providerId, item, shares, req.returnable(), req.givenOn(), req.expectedBackOn(), req.note(), "COURSE", req.courseId());
    }

    private record Share(StudentEntity student, int quantity) {
    }

    /** The common part of both give-outs; the item row is already locked. */
    private EquipmentGiveResponse giveOut(UUID providerId, EquipmentItemEntity item, List<Share> shares, boolean returnable, LocalDate givenOnRaw,
                                          LocalDate expectedBack, String noteRaw, String via, UUID courseId) {
        LocalDate today = StatsDays.today(clock);
        LocalDate givenOn = givenOnRaw == null ? today : givenOnRaw;
        if (givenOn.isBefore(AttendanceRules.EARLIEST_DAY) || givenOn.isAfter(today)) {
            throw bad("EQUIPMENT_DATE_INVALID", "The date given must be between 2000 and today.");
        }
        if (expectedBack != null && (!returnable || expectedBack.isBefore(givenOn) || expectedBack.isAfter(givenOn.plusYears(10)))) {
            throw bad("EQUIPMENT_DATE_INVALID", "The expected return day is only for equipment that comes back, on or after the day given, within 10 years.");
        }
        String note = cleanNote(noteRaw);
        long requested = shares.stream().mapToLong(Share::quantity).sum();
        long out = stock.out(item.getId());
        long available = item.getTotalQuantity() - out;
        if (requested > available) {
            throw ApiException.withDetails(HttpStatus.CONFLICT, "EQUIPMENT_NOT_AVAILABLE",
                    "Not enough in stock: " + available + " available, " + requested + " requested.",
                    Map.of("availableQuantity", available, "requestedQuantity", requested));
        }
        var me = accounts.getReferenceById(Caller.accountId());
        List<EquipmentLoanEntity> made = new ArrayList<>();
        for (Share s : shares) {
            EquipmentLoanEntity l = new EquipmentLoanEntity();
            l.setItem(item);
            l.setStudent(s.student());
            l.setQuantity(s.quantity());
            l.setReturnable(returnable);
            l.setGivenOn(givenOn);
            l.setExpectedBackOn(expectedBack);
            l.setNote(note);
            l.setRecordedBy(me);
            made.add(l);
        }
        loans.saveAllAndFlush(made);
        long outAfter = out;
        for (EquipmentLoanEntity l : made) {
            if (!returnable) {
                stock.change(item, -l.getQuantity(), AdjustmentReason.GIVEN_AWAY, note, l, givenOn, outAfter);
            }
        }
        if (returnable) {
            outAfter = out + requested;
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("returnable", returnable);
        d.put("loanCount", made.size());
        d.put("totalQuantity", requested);
        d.put("via", via);
        if (courseId != null) {
            d.put("courseId", courseId);
        }
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EQUIPMENT_GIVEN, ActivityActions.TARGET_EQUIPMENT,
                item.getId(), d);
        return new EquipmentGiveResponse(made.stream().map(l -> mapper.loan(l, today)).toList(), mapper.item(item, outAfter));
    }

    // ---------------------------------------------------------------- take back

    @Override
    @Transactional
    public EquipmentReturnResponse takeBack(UUID providerId, UUID itemId, UUID loanId, EquipmentReturnRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        EquipmentItemEntity item = lock(providerId, itemId);
        EquipmentLoanEntity loan = loans.findOfItem(loanId, itemId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EQUIPMENT_LOAN_NOT_FOUND", "Loan not found."));
        if (!loan.isReturnable()) {
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_LOAN_NOT_RETURNABLE", "This was given for good (Geri alınmayacak), so nothing comes back.");
        }
        int outstanding = loan.outstanding();
        if (outstanding == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_LOAN_ALREADY_RETURNED", "Everything of this loan is back already.");
        }
        int quantity = req.quantity();
        if (quantity > outstanding) {
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_RETURN_TOO_MANY", "The student holds " + outstanding + " of this loan, not " + quantity + ".");
        }
        LocalDate today = StatsDays.today(clock);
        LocalDate returnedOn = req.returnedOn() == null ? today : req.returnedOn();
        if (returnedOn.isBefore(loan.getGivenOn()) || returnedOn.isAfter(today)) {
            throw bad("EQUIPMENT_DATE_INVALID", "The return day must be between the day given and today.");
        }
        long out = stock.out(itemId);
        ReturnCondition condition = req.condition();
        loan.setReturnedQuantity(loan.getReturnedQuantity() + quantity);
        if (condition == ReturnCondition.KAYIP) {
            loan.setLostQuantity(loan.getLostQuantity() + quantity);
        } else if (condition == ReturnCondition.HASARLI) {
            loan.setDamagedQuantity(loan.getDamagedQuantity() + quantity);
        }
        loan.setReturnedOn(returnedOn);
        loan.setReturnCondition(condition);
        loan.setReturnedBy(accounts.getReferenceById(Caller.accountId()));
        loans.saveAndFlush(loan);
        long outAfter = out - quantity;
        if (condition == ReturnCondition.KAYIP) {
            stock.change(item, -quantity, AdjustmentReason.LOST_ON_RETURN, null, loan, returnedOn, outAfter);
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("loanId", loanId);
        d.put("quantity", quantity);
        d.put("condition", condition.name());
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EQUIPMENT_RETURNED, ActivityActions.TARGET_EQUIPMENT,
                itemId, d);
        return new EquipmentReturnResponse(mapper.loan(loan, today), mapper.item(item, outAfter));
    }

    // ---------------------------------------------------------------- reads (never gated)

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EquipmentLoanResponse> itemLoans(UUID providerId, UUID itemId, LoanStatusFilter status, int page, int size) {
        access.load(providerId);
        items.findByIdAndProvider_Id(itemId, providerId).orElseThrow(EquipmentServiceImpl::notFound);
        LocalDate today = StatsDays.today(clock);
        return PageResponse.of(loans.findOfItemByStatus(itemId, filter(status), PageRequest.of(page, size)), l -> mapper.loan(l, today));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EquipmentLoanResponse> allLoans(UUID providerId, UUID itemId, String q, LoanStatusFilter status, boolean overdueOnly,
                                                        EquipmentLoanSort sort, int page, int size) {
        access.load(providerId);
        if (itemId != null) {
            items.findByIdAndProvider_Id(itemId, providerId).orElseThrow(EquipmentServiceImpl::notFound);
        }
        LocalDate today = StatsDays.today(clock);
        String needle = Text.trimToNull(q) == null ? null : "%" + Text.escapeLike(Text.fold(Text.normalizeName(q))) + "%";
        Specification<EquipmentLoanEntity> spec = (root, query, cb) -> {
            Path<EquipmentItemEntity> item = root.get("item");
            Path<StudentEntity> student = root.get("student");
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(item.get("provider").get("id"), providerId));
            if (itemId != null) {
                where.add(cb.equal(item.get("id"), itemId));
            }
            Expression<String> studentName = SortSupport.fold(cb, cb.concat(cb.concat(student.get("firstName"), " "), student.get("lastName")));
            Expression<String> itemName = SortSupport.fold(cb, item.get("name"));
            if (needle != null) {
                where.add(cb.or(cb.like(studentName, needle, '\\'), cb.like(itemName, needle, '\\')));
            }
            Predicate open = cb.and(cb.isTrue(root.get("returnable")), cb.lessThan(root.<Integer>get("returnedQuantity"), root.<Integer>get("quantity")));
            if (overdueOnly) {
                where.add(cb.and(open, cb.lessThan(root.<LocalDate>get("expectedBackOn"), today)));
            } else if (status == LoanStatusFilter.OPEN) {
                where.add(open);
            } else if (status == LoanStatusFilter.CLOSED) {
                where.add(cb.not(open));
            }
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                List<Order> order = new ArrayList<>();
                EquipmentLoanSort by = sort == null ? EquipmentLoanSort.GIVEN_DESC : sort;
                switch (by) {
                    case GIVEN_ASC, GIVEN_DESC -> { }
                    case EXPECTED_ASC, EXPECTED_DESC -> {
                        order.add(cb.asc(cb.selectCase().when(cb.isNull(root.get("expectedBackOn")), 1).otherwise(0)));
                        order.add(SortSupport.order(cb, root.get("expectedBackOn"), by == EquipmentLoanSort.EXPECTED_ASC));
                    }
                    case ITEM_ASC, ITEM_DESC -> order.add(SortSupport.order(cb, itemName, by == EquipmentLoanSort.ITEM_ASC));
                    case STUDENT_ASC, STUDENT_DESC -> order.add(SortSupport.order(cb, studentName, by == EquipmentLoanSort.STUDENT_ASC));
                    case QUANTITY_ASC, QUANTITY_DESC -> order.add(SortSupport.order(cb, root.get("quantity"), by == EquipmentLoanSort.QUANTITY_ASC));
                }
                order.add(SortSupport.order(cb, root.get("givenOn"), by == EquipmentLoanSort.GIVEN_ASC));
                order.add(SortSupport.order(cb, root.get("createdAt"), by == EquipmentLoanSort.GIVEN_ASC));
                order.add(cb.desc(root.get("id")));
                query.orderBy(order);
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        return PageResponse.of(loans.findAll(spec, PageRequest.of(page, size)), l -> mapper.loan(l, today));
    }

    @Override
    @Transactional(readOnly = true)
    public EquipmentStudentLoansResponse studentLoans(UUID providerId, UUID studentId, LoanStatusFilter status, int page, int size) {
        access.load(providerId);
        students.findByIdAndProvider_Id(studentId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Student not found."));
        LocalDate today = StatsDays.today(clock);
        PageResponse<EquipmentLoanResponse> result = PageResponse.of(
                loans.findOfStudentByStatus(studentId, providerId, filter(status), PageRequest.of(page, size)), l -> mapper.loan(l, today));
        return new EquipmentStudentLoansResponse(loans.heldBy(studentId, providerId), result);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EquipmentLoanResponse> overdue(UUID providerId, int page, int size) {
        access.load(providerId);
        LocalDate today = StatsDays.today(clock);
        return PageResponse.of(loans.findOverdue(providerId, today, PageRequest.of(page, size)), l -> mapper.loan(l, today));
    }

    // ---------------------------------------------------------------- helpers

    private EquipmentItemEntity lock(UUID providerId, UUID itemId) {
        return items.lockByIdAndProvider(itemId, providerId).orElseThrow(EquipmentServiceImpl::notFound);
    }

    private static String filter(LoanStatusFilter s) {
        return (s == null ? LoanStatusFilter.ALL : s).name();
    }

}
