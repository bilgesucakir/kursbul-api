package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.math.BigDecimal;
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
 *   <li>{@code overdue}: true when the period of today is not recorded (MONTHLY, YEARLY), or a ONE_TIME or PER_TERM course has no record for the student's
 *       enrolment, or a PER_SESSION course has a past lesson without a record; false when it is recorded, or the student's first aidat period or the payment dates of a ONE_TIME course are still ahead.</li>
 *   <li>{@code unpaidLessons} / {@code unpaidSince}: PER_SESSION only (else null): how many past lessons have no record, and the day of the first of them (null
 *       when there is none).</li>
 *   <li>{@code openAmount}: what is not paid: {@code amount}, for PER_SESSION times {@code unpaidLessons}; null when {@code overdue} is false.</li>
 *   <li>{@code dueOn} / {@code late}: the last payment day the kurum set (the reminder's last day of this month, or the end of the payment dates of a
 *       ONE_TIME course), null when none is set; late = {@code overdue} and that day has passed.</li>
 *   <li>{@code amount}: what the form of a record is pre-filled with (the personal amount, else the price of the course).</li>
 * </ul>
 */
public record DuesStatusResponse(UUID courseId, String courseName, BillingPeriod billingPeriod, UUID studentId, String firstName, String lastName,
                                 UUID enrolmentId, LocalDate currentPeriodStart, LocalDate currentPeriodEnd, LocalDate lastPaidPeriodStart,
                                 LocalDate paidUntil, LocalDate lastPaidOn, boolean overdue, LocalDate dueOn,
                                 boolean late, BigDecimal amount, Integer unpaidLessons, LocalDate unpaidSince, BigDecimal openAmount) {
}
