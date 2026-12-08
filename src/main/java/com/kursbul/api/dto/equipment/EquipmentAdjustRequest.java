package com.kursbul.api.dto.equipment;

import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A stock change by hand: {@code delta} is signed and not 0. LOST (Kayboldu) and DAMAGED (Hasarlı, kullanılamaz) must be negative; COUNT_CORRECTION
 * (Sayım düzeltmesi) may be either. The other reasons are written by the server only.
 */
public record EquipmentAdjustRequest(
        @NotNull @Min(-1_000_000) @Max(1_000_000) Integer delta,
        @NotNull AdjustmentReason reason,
        @Size(max = 600) String note) {
}
