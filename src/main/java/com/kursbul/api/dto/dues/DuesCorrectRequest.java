package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Correct a RECORDED record: amount, paid-on date and note (a full replace, a null note clears it), with the {@code version} that was read (409
 * {@code STALE_VERSION} when it moved). The period, student and course never change (cancel and record again). {@code differentAmountEntered} is
 * computed again against the pre-fill the record was made with.
 */
public record DuesCorrectRequest(
        @NotNull Integer version,
        @NotNull @DecimalMin("0.01") @DecimalMax("1000000.00") @Digits(integer = 7, fraction = 2) BigDecimal amount,
        @NotNull LocalDate paidOn,
        @Size(max = 500) String note) {
}
