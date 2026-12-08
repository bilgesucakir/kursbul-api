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
 */
public record DuesMultiPeriodRequest(
        @NotNull UUID studentId,
        @NotEmpty @Size(max = 36) List<@NotNull LocalDate> periods,
        @DecimalMin("0.01") @DecimalMax("1000000.00") @Digits(integer = 7, fraction = 2) BigDecimal amount,
        LocalDate paidOn,
        @Size(max = 500) String note) {
}
