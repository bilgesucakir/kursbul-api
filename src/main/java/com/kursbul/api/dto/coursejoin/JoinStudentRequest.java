package com.kursbul.api.dto.coursejoin;

import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** The student of a join: the short form (no health data, no notes). {@code gender} is needed for a SPORTS course with a gender rule, {@code grade} (1 to 13) for EDUCATION. */
public record JoinStudentRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String lastName,
        @NotNull LocalDate birthDate,
        Gender gender,
        @Min(1) @Max(13) Integer grade) {

    public JoinStudentRequest {
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
    }

    @Override
    public String toString() {
        return "JoinStudentRequest[hidden]";
    }
}
