package com.kursbul.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Switches the plan of a provider's running membership by hand (admin panel A3): {@code STARTER} or {@code PRO}, with a required note. */
public record AdminPlanRequest(@NotNull @Pattern(regexp = "STARTER|PRO") String plan, @NotBlank @Size(max = 500) String note) {
}
