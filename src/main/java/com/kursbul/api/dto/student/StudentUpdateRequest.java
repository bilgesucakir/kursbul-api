package com.kursbul.api.dto.student;

import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Edits a student (doc 30): the whole editable form with the version that was read. The flags and the source cannot be sent. */
public record StudentUpdateRequest(
        @NotNull Integer version,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String lastName,
        @NotNull LocalDate birthDate,
        Gender gender,
        @Min(1) @Max(13) Integer schoolGrade,
        @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String guardianFirstName,
        @Size(max = 100) @Pattern(regexp = Text.PERSON_NAME) String guardianLastName,
        @Size(max = 30) String guardianPhone,
        @Size(max = 254) @Pattern(regexp = Text.EMAIL) String guardianEmail,
        GuardianRelationship guardianRelationship,
        @Size(max = 30) String studentPhone,
        @Size(max = 254) @Pattern(regexp = Text.EMAIL) String studentEmail,
        @Size(max = 1000) String note) implements StudentFields {

    public StudentUpdateRequest {
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
        guardianFirstName = Text.trimToNull(Text.normalizeName(guardianFirstName));
        guardianLastName = Text.trimToNull(Text.normalizeName(guardianLastName));
        guardianEmail = Text.normalizeEmail(Text.trimToNull(guardianEmail));
        studentEmail = Text.normalizeEmail(Text.trimToNull(studentEmail));
    }

    @Override
    public String toString() {
        return "StudentUpdateRequest[hidden]";
    }
}
