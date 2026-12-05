package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Sign-up body. Only these fields exist: a role or any other extra field makes the request fail with 400. */
public record RegisterRequest(
        @NotBlank @Email @Pattern(regexp = Text.EMAIL) @Size(max = 254) String email,
        @NotBlank @Size(max = 128) String password,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String lastName,
        @NotNull @Past LocalDate birthDate,
        @NotNull SignUpAccountType accountType,
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String acceptedTermsVersion,
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String acceptedPrivacyVersion) {

    public RegisterRequest {
        email = Text.normalizeEmail(email);
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
    }

    @Override
    public String toString() {
        return "RegisterRequest[hidden]";
    }
}
