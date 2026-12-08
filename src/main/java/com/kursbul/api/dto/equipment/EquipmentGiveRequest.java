package com.kursbul.api.dto.equipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * "Ver": give an item to one or more students, a quantity each. All or nothing. {@code returnable} true = "Geri alınacak", false = "Geri alınmayacak".
 * {@code givenOn} defaults to today; {@code expectedBackOn} is optional and only for a returnable give-out.
 */
public record EquipmentGiveRequest(
        @NotNull Boolean returnable,
        LocalDate givenOn,
        LocalDate expectedBackOn,
        @Size(max = 600) String note,
        @NotEmpty @Size(max = 200) List<@Valid @NotNull EquipmentLoanStudentRequest> students) {
}
