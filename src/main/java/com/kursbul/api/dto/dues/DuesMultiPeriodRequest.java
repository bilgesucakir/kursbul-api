package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * "Birden fazla dönemi ödendi say": several periods (at most 36) of one student in one request, each one its own record, with a shared paid-on
 * date and note (for example "peşin ödendi"). Each period gets its own pre-fill; {@code amount}, when given, is used for every period. One
 * period that is already recorded makes the whole request a 409 and nothing is saved.
 *
 * <p>{@code periodLabels} (optional) are the term names of a {@code PER_TERM} course ("Güz dönemi"): the label at index i belongs to {@code periods[i]}
 * (so the list has the same length as {@code periods}; an entry may be null or blank for no label; at most 60 characters). Labels are ignored for
 * the other billing periods, as on the single record. Without the field no period has a label (400 {@code VALIDATION_FAILED} when the lengths differ).
 *
 * <p>{@code periodEnds} (optional) are the last days of the terms, matched to {@code periods} in the same way.
 */
public record DuesMultiPeriodRequest(
        @NotNull UUID studentId,
        @NotEmpty @Size(max = 36) List<@NotNull LocalDate> periods,
        @Size(max = 36) List<LocalDate> periodEnds,
        @Size(max = 36) List<@Size(max = 60) String> periodLabels,
        @DecimalMin("0.01") @DecimalMax("1000000.00") @Digits(integer = 7, fraction = 2) BigDecimal amount,
        LocalDate paidOn,
        @Size(max = 500) String note) {
}
