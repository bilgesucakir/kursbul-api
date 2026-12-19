package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The aidat of a course as its member sees it (doc 20, doc 33): the payment setting of the course and, per student linked to the account with an open
 * enrolment in it, the recorded payments and the periods still to pay. Read only; Kursbul only shows what the kurum recorded.
 *
 * <p>{@code billingPeriod}, {@code priceAmount} are null and {@code courseFree} is true for a course without aidat (old payments are still listed).
 * {@code reminder} is the payment period of a MONTHLY course (days of the month, doc 33 section 17).
 *
 * <p>{@code payments} are the RECORDED records (cancelled ones are not shown), newest period first, at most 200. {@code periodStart} / {@code periodEnd}
 * are null for a ONE_TIME payment. {@code due} lists the periods that are not recorded yet with the same rule as the kurum's "paid until" view
 * ({@link DuesStatusResponse}): MONTHLY every month from the student's first aidat period up to this month (the last 24), YEARLY the 12 months that
 * hold today, ONE_TIME the single payment; PER_TERM and PER_SESSION have no calendar rule, so {@code due} is empty. {@code dueDate} is the last day of
 * the payment period of that month (the reminder's end day, cut to the month length), else the last day of the period; null for ONE_TIME.
 * {@code overdue} is true when {@code dueDate} has passed, or for ONE_TIME always. {@code amount} is the student's personal amount, else the course price.
 * {@code paidUntil} is the last day of the latest recorded period (null when none, or ONE_TIME).
 */
public record MemberDuesResponse(UUID courseId, String courseName, BillingPeriod billingPeriod, BigDecimal priceAmount, String currency, boolean courseFree,
                                 DuesReminderResponse reminder, List<Student> students) {

    public record Student(UUID studentId, String firstName, String lastName, LocalDate paidUntil, List<Payment> payments, List<Due> due) {
    }

    public record Payment(UUID id, BillingPeriod billingPeriod, LocalDate periodStart, LocalDate periodEnd, String periodLabel, BigDecimal amount,
                          LocalDate paidOn) {
    }

    public record Due(LocalDate periodStart, LocalDate periodEnd, LocalDate dueDate, BigDecimal amount, boolean overdue) {
    }
}
