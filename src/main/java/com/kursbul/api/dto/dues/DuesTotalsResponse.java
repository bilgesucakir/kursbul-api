package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Totals of the RECORDED dues of a provider that were paid between {@code from} and {@code to} (both included), per billing period and period
 * start (cancelled records are not counted). {@code periodStart} is null for ONE_TIME. Amounts are in {@code currency} (TRY).
 */
public record DuesTotalsResponse(LocalDate from, LocalDate to, String currency, List<Row> rows, long totalCount, BigDecimal totalAmount) {

    public record Row(BillingPeriod billingPeriod, LocalDate periodStart, long count, BigDecimal total) {
    }
}
