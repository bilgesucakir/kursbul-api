package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.enums.DuesStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One dues record (doc 33). {@code periodStart} / {@code periodEnd} are null for a ONE_TIME record; for a term start and a lesson date the end is
 * the start itself. {@code prefillAmount} is what the amount was pre-filled with when the record was made; {@code differentAmountEntered} is
 * computed by the server. {@code cancelReason}, {@code cancelledAt} and {@code cancelledByName} are set for a CANCELLED record only; the names
 * are the manager's first and last name, or null when that account is gone.
 */
public record DuesRecordResponse(UUID id, UUID courseId, String courseName, UUID studentId, String firstName, String lastName, int version,
                                 BillingPeriod billingPeriod, LocalDate periodStart, LocalDate periodEnd, String periodLabel, BigDecimal amount,
                                 BigDecimal prefillAmount, boolean differentAmountEntered, LocalDate paidOn, String note, DuesStatus status,
                                 String cancelReason, Instant cancelledAt, String cancelledByName, String recordedByName, String updatedByName,
                                 Instant createdAt, Instant updatedAt) {
}
