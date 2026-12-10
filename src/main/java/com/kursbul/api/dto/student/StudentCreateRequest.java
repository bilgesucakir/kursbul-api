package com.kursbul.api.dto.student;

import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.util.Text;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A student the kurum adds by hand (doc 30). {@code appliedViaApp} and {@code source} are not fields: a body that holds them is 400.
 * Under 18 needs the guardian (first and last name and a phone or an email); a student phone or email is for 18 and over only.
 * {@code courseIds} enrols the student in those courses at once (today as the start date, regular price). {@code courses} does the same with
 * options per course ({@code startDate}, {@code firstDuesPeriodStart}, {@code keepDiscountedPrice}, the shape of {@code POST .../enrolments});
 * an id in both lists takes the entry of {@code courses}, the same course twice in {@code courses} is 400 {@code DUPLICATE_COURSE}. Together
 * at most 20 distinct courses. All or nothing: one wrong course and no student is saved.
 */
public record StudentCreateRequest(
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
        @Size(max = 1000) String note,
        @Size(max = 20) List<@NotNull UUID> courseIds,
        @Size(max = 20) List<@NotNull @Valid EnrolRequest> courses) implements StudentFields {

    public StudentCreateRequest {
        firstName = Text.normalizeName(firstName);
        lastName = Text.normalizeName(lastName);
        guardianFirstName = Text.trimToNull(Text.normalizeName(guardianFirstName));
        guardianLastName = Text.trimToNull(Text.normalizeName(guardianLastName));
        guardianEmail = Text.normalizeEmail(Text.trimToNull(guardianEmail));
        studentEmail = Text.normalizeEmail(Text.trimToNull(studentEmail));
    }

    @Override
    public String toString() {
        return "StudentCreateRequest[hidden]";
    }
}
