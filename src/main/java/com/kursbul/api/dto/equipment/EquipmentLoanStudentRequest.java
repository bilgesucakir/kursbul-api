package com.kursbul.api.dto.equipment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** One student of a give-out and the quantity that student gets. */
public record EquipmentLoanStudentRequest(
        @NotNull UUID studentId,
        @NotNull @Min(1) @Max(1_000_000) Integer quantity) {
}
