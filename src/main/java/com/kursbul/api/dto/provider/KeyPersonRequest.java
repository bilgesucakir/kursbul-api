package com.kursbul.api.dto.provider;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A founder / key person (only for clubs and schools). Shown only to the provider's managers for now. */
public record KeyPersonRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 100) String title,
        @Size(max = 30) String phone,
        @Email @Size(max = 254) String email) {
}
