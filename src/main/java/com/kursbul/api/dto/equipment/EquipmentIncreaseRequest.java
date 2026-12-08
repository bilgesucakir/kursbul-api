package com.kursbul.api.dto.equipment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** "Adet artır": add pieces to an existing type (reason PURCHASED, Satın alındı). */
public record EquipmentIncreaseRequest(
        @NotNull @Min(1) @Max(1_000_000) Integer quantity,
        @Size(max = 600) String note) {
}
