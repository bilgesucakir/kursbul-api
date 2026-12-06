package com.kursbul.api.dto.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The versions of the terms of use and the privacy notice the account holder accepts again. Both must be the current ones (400 LEGAL_VERSION_OUTDATED). */
public record AcceptLegalRequest(
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String termsVersion,
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String privacyVersion) {
}
