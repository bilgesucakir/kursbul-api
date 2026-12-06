package com.kursbul.api.dto.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The KVKK consents given in this step (doc 07). Every text has its own version, and each must be the current one
 * (400 LEGAL_VERSION_OUTDATED, docs/26): {@code privacyNoticeVersion} is the privacy notice (aydınlatma metni),
 * {@code healthConsentVersion} the explicit consent for health data (required when the health block is sent),
 * {@code guardianVersion} the guardian declaration (required when the applicant is under 18). Each consent record
 * stores the version of its own text. The two flags are checkboxes: {@code guardianConsent} must be true when the
 * applicant is under 18, {@code healthDataConsent} when health data is sent. A field that does not apply is ignored.
 */
public record ConsentsRequest(
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String privacyNoticeVersion,
        Boolean guardianConsent,
        Boolean healthDataConsent,
        @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String healthConsentVersion,
        @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String guardianVersion) {
}
