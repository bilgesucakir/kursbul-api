package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One active student of one course with the "paid until" view (doc 33 section 8a). Read-only, computed from the records; nothing is a debt.
 *
 * <ul>
 *   <li>{@code lastPaidPeriodStart} / {@code paidUntil}: the start and the last day of the latest RECORDED period of this course (only records made with the
 *       course's current billing period count). Null when nothing is recorded, and always null for {@code ONE_TIME}. {@code paidUntil} can be after
 *       today (paid in advance); for {@code PER_TERM} and {@code PER_SESSION} it is the same date as the start.</li>
 *   <li>{@code lastPaidOn}: the latest payment date of those records.</li>
 *   <li>{@code currentPeriodStart} / {@code currentPeriodEnd}: the period of today (MONTHLY: this month, YEARLY: the student's own 12 months that hold
 *       today); null when it is not defined (PER_TERM, PER_SESSION, ONE_TIME) or today is before the student's first aidat period.</li>
 *   <li>{@code overdue}: true when the period of today is not recorded (MONTHLY, YEARLY), or a ONE_TIME course has no record for the student; false when it is
 *       recorded or the student's first aidat period is still ahead; <b>null</b> (not applicable) for PER_TERM and PER_SESSION, which have no calendar rule.</li>
 * </ul>
 */
public record DuesStatusResponse(UUID courseId, String courseName, BillingPeriod billingPeriod, UUID studentId, String firstName, String lastName,
                                 UUID enrolmentId, LocalDate currentPeriodStart, LocalDate currentPeriodEnd, LocalDate lastPaidPeriodStart,
                                 LocalDate paidUntil, LocalDate lastPaidOn, Boolean overdue) {
}
