package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * "Seçilenler ödedi": the same period for many students of one course (at most 200), each with its own pre-fill (no amount in the request).
 * Students that already have a RECORDED record for the period are skipped and listed; a student that is not enrolled for the period is a 400 and
 * nothing is saved. {@code period} as in {@link DuesRecordRequest}; for a yearly course it is the month the period starts in, default each
 * student's own first dues month.
 * {@code periodEnd}: the last day of a term (PER_TERM), ignored for the other billing periods.
 */
public record DuesBulkRequest(
        @NotEmpty @Size(max = 200) List<@NotNull UUID> studentIds,
        LocalDate period,
        LocalDate periodEnd,
        @Size(max = 60) String periodLabel,
        LocalDate paidOn,
        @Size(max = 500) String note) {
}
