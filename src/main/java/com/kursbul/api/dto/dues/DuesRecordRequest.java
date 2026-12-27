package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Record one period of one student ("Ödendi"). {@code period}: a date of the month (monthly), the month the 12 months start in (yearly; default the
 * month of the student's first dues period or enrolment start), the term start (per term, with an optional {@code periodLabel}) or the lesson date
 * (per session); not needed for a one-time course. {@code amount} null = the pre-filled amount; another value sets {@code differentAmountEntered}.
 * {@code paidOn} default today (not in the future). The server decides everything else.
 * {@code periodEnd}: the last day of a term (PER_TERM), ignored for the other billing periods.
 */
public record DuesRecordRequest(
        @NotNull UUID studentId,
        LocalDate period,
        LocalDate periodEnd,
        @Size(max = 60) String periodLabel,
        @DecimalMin("0.01") @DecimalMax("1000000.00") @Digits(integer = 7, fraction = 2) BigDecimal amount,
        LocalDate paidOn,
        @Size(max = 500) String note) {
}
