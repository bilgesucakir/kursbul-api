package com.kursbul.api.dto.equipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The confirm of an upload: the {@code checkToken} of the check and the rows the check returned that were not ERROR (rows the kurum switched to skip
 * have {@code skip: true}; they stay in the list so the stock fingerprint covers them). The server checks every row again.
 */
public record EquipmentConfirmRequest(
        @NotBlank @Size(max = 100) String checkToken,
        @NotEmpty @Size(max = 500) List<@Valid @NotNull Row> rows) {

    /** One row: the line number of the file (for messages), the name, the quantity (the sum for merged rows), the note and whether it is skipped. */
    public record Row(
            @NotNull @Min(1) Integer line,
            @NotBlank @Size(max = 200) String name,
            @NotNull @Min(0) @Max(1_000_000) Integer quantity,
            @Size(max = 600) String note,
            boolean skip) {
    }
}
