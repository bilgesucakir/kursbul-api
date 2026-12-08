package com.kursbul.api.dto.dues;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cancel a RECORDED record: a reason is required (up to 500 characters); the version that was read. The record stays visible as CANCELLED. */
public record DuesCancelRequest(@NotNull Integer version, @NotBlank @Size(max = 500) String reason) {
}
