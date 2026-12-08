package com.kursbul.api.dto.equipment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/** "Ver" to a whole course: every student with an open enrolment in the course gets the same quantity. */
public record EquipmentGiveCourseRequest(
        @NotNull UUID courseId,
        @NotNull @Min(1) @Max(1_000_000) Integer quantity,
        @NotNull Boolean returnable,
        LocalDate givenOn,
        LocalDate expectedBackOn,
        @Size(max = 600) String note) {
}
