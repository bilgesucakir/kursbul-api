package com.kursbul.api.service.dues.impl;

import com.kursbul.api.dto.dues.DuesReminderResponse;
import com.kursbul.api.dto.dues.MemberDuesResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.dues.DuesMapper;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.dues.DuesPaymentRepository;
import com.kursbul.api.service.coursespace.support.CourseMembership;
import com.kursbul.api.service.dues.MemberDuesService;
import com.kursbul.api.util.dues.DuesReminderRules;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.dues.DuesRules.Window;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The member side of the aidat (doc 20, doc 33), read only. "Recorded" and "still to pay" follow the kurum's "paid until" view
 * ({@code DuesServiceImpl.status}): a period is paid when a RECORDED record with the course's current billing period exists for it, and the first
 * period of a student is the one of the enrolment ({@link DuesRules#windowOf}). Only the students linked to the account are read.
 */
@Service
public class MemberDuesServiceImpl implements MemberDuesService {

    private static final String CURRENCY = "TRY";
    private static final int MAX_PAYMENTS = 200;
    private static final int MAX_DUE_MONTHS = 24;

    private final CourseMembership membership;
    private final CourseRepository courses;
    private final DuesPaymentRepository payments;
    private final DuesMapper mapper;
    private final Clock clock;

    public MemberDuesServiceImpl(CourseMembership membership, CourseRepository courses, DuesPaymentRepository payments, DuesMapper mapper, Clock clock) {
        this.membership = membership;
        this.courses = courses;
        this.payments = payments;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public MemberDuesResponse dues(UUID accountId, UUID courseId) {
        List<CourseEnrolmentEntity> own = membership.ownEnrolments(accountId, courseId);
        CourseEntity course = courses.findById(courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        boolean hasDues = DuesRules.hasDues(course);
        BillingPeriod billing = hasDues ? course.getBillingPeriod() : null;
        DuesReminderResponse reminder = mapper.reminder(course);
        LocalDate today = clock.instant().atZone(DuesRules.ZONE).toLocalDate();

        Map<UUID, List<DuesPaymentEntity>> byStudent = new LinkedHashMap<>();
        if (!own.isEmpty()) {
            Set<UUID> ids = own.stream().map(e -> e.getStudent().getId()).collect(Collectors.toSet());
            for (DuesPaymentEntity d : payments.findRecordedOfStudents(courseId, ids)) {
                byStudent.computeIfAbsent(d.getStudent().getId(), k -> new ArrayList<>()).add(d);
            }
        }
        List<MemberDuesResponse.Student> students = new ArrayList<>();
        for (CourseEnrolmentEntity e : own) {
            StudentEntity s = e.getStudent();
            List<DuesPaymentEntity> records = byStudent.getOrDefault(s.getId(), List.of());
            List<MemberDuesResponse.Payment> paid = records.stream().limit(MAX_PAYMENTS).map(MemberDuesServiceImpl::payment).toList();
            LocalDate paidUntil = null;
            List<MemberDuesResponse.Due> due = List.of();
            if (hasDues) {
                List<DuesPaymentEntity> current = records.stream().filter(d -> d.getBillingPeriod() == billing).toList();
                if (billing != BillingPeriod.ONE_TIME && !current.isEmpty()) {
                    paidUntil = DuesRules.periodEnd(billing, current.get(0).getPeriodStart());
                }
                due = due(course, billing, reminder, e, current, today);
            }
            students.add(new MemberDuesResponse.Student(s.getId(), s.getFirstName(), s.getLastName(), paidUntil, paid, due));
        }
        return new MemberDuesResponse(courseId, course.getName(), billing, hasDues ? course.getPriceAmount() : null, CURRENCY, !hasDues, reminder, students);
    }

    /** The unpaid periods up to today, oldest first. */
    private static List<MemberDuesResponse.Due> due(CourseEntity course, BillingPeriod billing, DuesReminderResponse reminder, CourseEnrolmentEntity e,
                                                    List<DuesPaymentEntity> recorded, LocalDate today) {
        BigDecimal amount = DuesRules.prefill(e, course);
        Set<LocalDate> paidStarts = new HashSet<>();
        recorded.forEach(d -> paidStarts.add(d.getPeriodStart()));
        List<MemberDuesResponse.Due> out = new ArrayList<>();
        switch (billing) {
            case MONTHLY -> {
                LocalDate first = YearMonth.from(today).minusMonths(MAX_DUE_MONTHS - 1L).atDay(1);
                LocalDate month = YearMonth.from(DuesRules.firstPeriodBase(e)).atDay(1);
                if (month.isBefore(first)) {
                    month = first;
                }
                for (; !month.isAfter(today); month = month.plusMonths(1)) {
                    Window w = DuesRules.windowOf(billing, month, e);
                    if (w == null || !DuesRules.overlaps(e, w) || paidStarts.contains(month)) {
                        continue;
                    }
                    LocalDate dueDate = w.end();
                    if (reminder.enabled()) {
                        YearMonth ym = YearMonth.from(month);
                        dueDate = ym.atDay(DuesReminderRules.clamp(reminder.endDay(), ym));
                    }
                    out.add(new MemberDuesResponse.Due(w.start(), w.end(), dueDate, amount, dueDate.isBefore(today)));
                }
            }
            case YEARLY -> {
                Window w = DuesRules.windowOf(billing, today, e);
                if (w != null && DuesRules.overlaps(e, w)) {
                    LocalDate[] range = DuesRules.recordRange(billing, today);
                    boolean covered = recorded.stream().anyMatch(d -> !d.getPeriodStart().isBefore(range[0]) && !d.getPeriodStart().isAfter(range[1]));
                    if (!covered) {
                        out.add(new MemberDuesResponse.Due(w.start(), w.end(), w.end(), amount, w.end().isBefore(today)));
                    }
                }
            }
            case ONE_TIME -> {
                if (recorded.isEmpty()) {
                    out.add(new MemberDuesResponse.Due(null, null, null, amount, true));
                }
            }
            case PER_TERM, PER_SESSION -> {
                // no calendar rule: nothing is due by the calendar
            }
        }
        return out;
    }

    private static MemberDuesResponse.Payment payment(DuesPaymentEntity d) {
        boolean oneTime = d.getBillingPeriod() == BillingPeriod.ONE_TIME;
        return new MemberDuesResponse.Payment(d.getId(), d.getBillingPeriod(), oneTime ? null : d.getPeriodStart(),
                oneTime ? null : DuesRules.periodEnd(d.getBillingPeriod(), d.getPeriodStart()), d.getPeriodLabel(), d.getAmount(), d.getPaidOn());
    }
}
