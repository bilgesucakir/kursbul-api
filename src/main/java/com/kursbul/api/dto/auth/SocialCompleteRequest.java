package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Finishes a Google / Apple sign-up. Same rules as email sign-up; no role field, the email comes from the signup token. */
public record SocialCompleteRequest(
        @NotBlank @Size(max = 8192) String signupToken,
        @NotNull @Past LocalDate birthDate,
        @NotNull SignUpAccountType accountType,
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String acceptedTermsVersion,
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String acceptedPrivacyVersion,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String lastName,
        @Size(max = 100) @Pattern(regexp = "^[^\\p{Cntrl}]*$") String deviceLabel) {

    public SocialCompleteRequest {
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
        deviceLabel = Text.trimToNull(deviceLabel);
    }

    @Override
    public String toString() {
        return "SocialCompleteRequest[hidden]";
    }
}
