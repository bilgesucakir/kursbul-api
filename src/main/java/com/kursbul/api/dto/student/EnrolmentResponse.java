package com.kursbul.api.dto.student;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.student.enums.StudentSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A student in a course. {@code open} = no end date. {@code applicationId} is set for enrolments that came from an application.
 * {@code personalAmount} is the student's own aidat amount (null = the course's regular price, doc 33). The {@code course...} price fields are the
 * course's current price as in the course list: {@code coursePriceAmount} / {@code courseCurrency} / {@code courseBillingPeriod} are null for a free
 * course ({@code courseFree}); {@code courseDiscountedPriceAmount} is the price after the discount and {@code courseHasActiveDiscount} says whether
 * the discount runs today.
 */
public record EnrolmentResponse(UUID id, UUID courseId, String courseName, LocalDate startDate, LocalDate endDate, boolean open,
                                StudentSource source, UUID applicationId, LocalDate firstDuesPeriodStart, BigDecimal personalAmount,
                                Instant createdAt, boolean courseFree, BigDecimal coursePriceAmount, String courseCurrency,
                                BillingPeriod courseBillingPeriod, BigDecimal courseDiscountedPriceAmount, boolean courseHasActiveDiscount) {
}
