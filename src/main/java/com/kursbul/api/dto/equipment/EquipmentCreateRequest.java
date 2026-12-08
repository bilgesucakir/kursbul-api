package com.kursbul.api.dto.equipment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** "Malzeme ekle": a new equipment type with its first quantity (0 or more). The name is the kurum's own text (at most 100 characters after trimming). */
public record EquipmentCreateRequest(
        @NotBlank @Size(max = 200) String name,
        @NotNull @Min(0) @Max(1_000_000) Integer quantity,
        @Size(max = 600) String note) {
}
