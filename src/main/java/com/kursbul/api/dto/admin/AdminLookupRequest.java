package com.kursbul.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The exact email of the account to find. In the body, never in the URL (so it stays out of proxy and access logs). */
public record AdminLookupRequest(@NotBlank @Size(max = 254) String email) {
}
