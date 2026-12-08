package com.kursbul.api.dto.equipment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Edit name and note of a type (a full replace: a missing note clears it). Needs the version that was read. */
public record EquipmentUpdateRequest(
        @NotNull Integer version,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 600) String note) {
}
