package com.kursbul.api.service.dues.impl;

import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.dues.DuesPaymentRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.service.dues.DuesReminderRunService;
import com.kursbul.api.service.dues.support.DuesReminderNotifier;
import com.kursbul.api.service.dues.support.DuesReminderNotifier.Candidate;
import com.kursbul.api.service.dues.support.DuesReminderNotifier.Outcome;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.dues.DuesReminderRules;
import com.kursbul.api.util.dues.DuesRules;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;

/**
 * The daily dues reminders (doc 33 section 17). Deliberately not one big transaction: the courses are read in pages, each course's candidates in one
 * short read, and every reminder is delivered by {@link DuesReminderNotifier} in its own transaction, so one failure never stops the rest and a rerun
 * (or a second instance) cannot send a reminder twice ({@code dues_reminder_sent}). The log holds counts only: no names, no addresses.
 */
@Service
public class DuesReminderRunServiceImpl implements DuesReminderRunService {

    private static final Logger log = LoggerFactory.getLogger(DuesReminderRunServiceImpl.class);
    private static final int COURSE_PAGE = 200;

    private final CourseRepository courses;
    private final CourseEnrolmentRepository enrolments;
    private final DuesPaymentRepository payments;
    private final EntitlementService entitlements;
    private final DuesReminderNotifier notifier;
    private final Clock clock;

    public DuesReminderRunServiceImpl(CourseRepository courses, CourseEnrolmentRepository enrolments, DuesPaymentRepository payments,
                                      EntitlementService entitlements, DuesReminderNotifier notifier, Clock clock) {
        this.courses = courses;
        this.enrolments = enrolments;
        this.payments = payments;
        this.entitlements = entitlements;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Override
    public Result runToday() {
        return run(StatsDays.today(clock));
    }

    @Override
    public Result run(LocalDate today) {
        int courseCount = 0;
        int candidates = 0;
        int sent = 0;
        int skipped = 0;
        int failed = 0;
        Map<UUID, Boolean> entitled = new HashMap<>(); // per provider, for this run
        int page = 0;
        Slice<CourseEntity> slice;
        do {
            slice = courses.findForDuesReminder(PageRequest.of(page++, COURSE_PAGE));
            for (CourseEntity course : slice.getContent()) {
                try {
                    DuesReminderKind kind = kindOf(course, today);
                    if (kind == null || !entitled.computeIfAbsent(course.getProvider().getId(), id -> entitlements.check(id, FeatureKey.DUES))) {
                        continue;
                    }
                    courseCount++;
                    int[] counts = remind(course, kind, today);
                    candidates += counts[0];
                    sent += counts[1];
                    skipped += counts[2];
                    failed += counts[3];
                } catch (RuntimeException e) {
                    failed++;
                    // The course id and the exception type only: messages can hold row values.
                    log.error("Dues reminders failed for course {}: {}", course.getId(), e.getClass().getSimpleName());
                }
            }
        } while (slice.hasNext());
        log.info("Dues reminders {}: {} courses, {} students without a record, {} sent, {} skipped, {} failed", today, courseCount, candidates, sent, skipped,
                failed);
        return new Result(today, courseCount, candidates, sent, skipped, failed);
    }

    private static DuesReminderKind kindOf(CourseEntity c, LocalDate today) {
        if (c.getDuesReminderStartDay() == null || c.getDuesReminderEndDay() == null || c.getBillingPeriod() != BillingPeriod.MONTHLY
                || !DuesRules.hasDues(c)) {
            return null;
        }
        return DuesReminderRules.kindOn(today, c.getDuesReminderStartDay(), c.getDuesReminderEndDay());
    }

    /** Reminds the students of one course; returns {candidates, sent, skipped, failed}. */
    private int[] remind(CourseEntity course, DuesReminderKind kind, LocalDate today) {
        LocalDate month = today.withDayOfMonth(1);
        // One enrolment per student: the one that started last (the list is newest first).
        Map<UUID, CourseEnrolmentEntity> latest = new LinkedHashMap<>();
        for (CourseEnrolmentEntity e : enrolments.findOpenOfActiveStudents(course.getId(), today)) {
            if (DuesRules.windowOf(BillingPeriod.MONTHLY, today, e) != null) { // this month is on or after the first aidat period
                latest.putIfAbsent(e.getStudent().getId(), e);
            }
        }
        int[] counts = new int[4];
        if (latest.isEmpty()) {
            return counts;
        }
        Set<UUID> paid = Set.copyOf(payments.findRecordedStudentIds(course.getId(), latest.keySet(), BillingPeriod.MONTHLY, month, month));
        for (CourseEnrolmentEntity e : latest.values()) {
            StudentEntity s = e.getStudent();
            if (paid.contains(s.getId())) {
                continue;
            }
            counts[0]++;
            try {
                String address = s.getLinkedAccount() == null ? DuesReminderRules.addressOf(s, today) : null;
                Candidate candidate = DuesReminderNotifier.candidate(e.getId(), course.getId(), course.getName(), course.getProvider().getId(),
                        course.getProvider().getName(), today, course.getDuesReminderStartDay(), course.getDuesReminderEndDay(), kind, s.getLinkedAccount(),
                        address);
                Outcome outcome = notifier.deliver(candidate);
                if (outcome == Outcome.SENT) {
                    counts[1]++;
                } else {
                    counts[2]++;
                }
            } catch (RuntimeException ex) {
                counts[3]++;
                log.error("Dues reminder failed for enrolment {}: {}", e.getId(), ex.getClass().getSimpleName());
            }
        }
        return counts;
    }
}
