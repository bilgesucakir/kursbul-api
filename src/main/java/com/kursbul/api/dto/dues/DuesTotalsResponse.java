package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Totals of the RECORDED dues of a provider that were paid between {@code from} and {@code to} (both included), per billing period and period
 * start (cancelled records are not counted). {@code periodStart} is null for ONE_TIME. Amounts are in {@code currency} (TRY). {@code courses} is the
 * same total split per course (only courses with at least one counted record, sorted by course name); its counts and totals add up to
 * {@code totalCount} and {@code totalAmount}.
 */
public record DuesTotalsResponse(LocalDate from, LocalDate to, String currency, List<Row> rows, long totalCount, BigDecimal totalAmount,
                                 List<CourseRow> courses) {

    public record Row(BillingPeriod billingPeriod, LocalDate periodStart, long count, BigDecimal total) {
    }

    /** One course's share of the totals. */
    public record CourseRow(UUID courseId, String courseName, long count, BigDecimal total) {
    }
}
