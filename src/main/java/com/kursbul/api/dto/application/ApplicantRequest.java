package com.kursbul.api.dto.application;

import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * The person who takes the course (doc 03), a fresh snapshot on every application. Age is never sent: it is computed
 * from the birth date on the day of applying. {@code grade} (1 to 13, 13 = university) is for EDUCATION courses only.
 */
public record ApplicantRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String lastName,
        @NotNull LocalDate birthDate,
        @NotNull Gender gender,
        @Size(max = 30) String phone,
        @Min(1) @Max(13) Integer grade) {

    public ApplicantRequest {
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
    }

    @Override
    public String toString() {
        return "ApplicantRequest[hidden]";
    }
}
