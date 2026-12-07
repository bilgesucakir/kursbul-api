package com.kursbul.api.dto.coursejoin;

import com.kursbul.api.dto.application.ConsentsRequest;
import com.kursbul.api.dto.application.GuardianRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Join a course with its code (doc 31). The guardian block is required for a student under 18 and refused for an adult; the consents
 * are those of the application form (privacy notice version; for a minor also {@code guardianConsent} and {@code guardianVersion}; the
 * health fields do not apply and are ignored).
 */
public record CourseJoinRequest(
        @NotBlank @Size(max = 32) String code,
        @NotNull @Valid JoinStudentRequest student,
        @Valid GuardianRequest guardian,
        @NotNull @Valid ConsentsRequest consents) {

    @Override
    public String toString() {
        return "CourseJoinRequest[hidden]";
    }
}
