package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The students of one course with their own periods (doc 33 section 8c): what the payment entry screen shows. {@code today} is the server's day in Turkey;
 * a period that starts after it is a future one (it can be paid in advance, nobody is late for it). A course without aidat answers {@code courseFree} true
 * and no students.
 */
public record DuesStudentsResponse(UUID courseId, BillingPeriod billingPeriod, BigDecimal priceAmount, String currency, LocalDate today, boolean courseFree,
                                   DuesReminderResponse reminder, DuesWindowResponse paymentWindow, List<Student> students) {

    /** {@code amount} is what a new record is pre-filled with; {@code personalAmount} the student's own amount (null = the course's price). */
    public record Student(UUID studentId, String firstName, String lastName, boolean passive, BigDecimal amount, BigDecimal personalAmount, List<Period> periods) {
    }

    /** One period, oldest first. {@code start} is null for a one-time course; {@code paid} is null when no RECORDED record covers the period. */
    public record Period(LocalDate start, LocalDate end, Paid paid) {
    }

    /** The record that covers the period. */
    public record Paid(UUID duesId, BigDecimal amount, LocalDate paidOn, String periodLabel) {
    }
}
