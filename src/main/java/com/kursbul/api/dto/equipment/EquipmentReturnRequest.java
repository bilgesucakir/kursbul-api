package com.kursbul.api.dto.equipment;

import com.kursbul.api.entity.equipment.enums.ReturnCondition;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** "Geri al": take back {@code quantity} pieces of a loan in the given condition. A partial return is allowed. {@code returnedOn} defaults to today. */
public record EquipmentReturnRequest(
        @NotNull @Min(1) @Max(1_000_000) Integer quantity,
        @NotNull ReturnCondition condition,
        LocalDate returnedOn) {
}
