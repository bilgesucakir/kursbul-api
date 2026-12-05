package com.kursbul.api.dto.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The KVKK consents given in this step (doc 07). {@code privacyNoticeVersion} is the version of the privacy notice
 * (aydınlatma metni) the client showed; it is stored with every consent record of the application. The two flags are
 * checkboxes: {@code guardianConsent} must be true when the applicant is under 18, {@code healthDataConsent} when
 * health data is sent. A checkbox that does not apply is ignored.
 */
public record ConsentsRequest(
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String privacyNoticeVersion,
        Boolean guardianConsent,
        Boolean healthDataConsent) {
}
