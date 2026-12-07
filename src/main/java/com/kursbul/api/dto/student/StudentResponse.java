package com.kursbul.api.dto.student;

import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One student with all fields and all enrolments, open first then ended (doc 30). {@code linkedToAccount} says that a Kursbul account
 * sees this student; the account itself is never shown. Contains personal data of children: the controller is for the provider's managers only.
 */
public record StudentResponse(UUID id, int version, String firstName, String lastName, LocalDate birthDate, int age, Gender gender, Integer schoolGrade,
                              String guardianFirstName, String guardianLastName, String guardianPhone, String guardianEmail,
                              GuardianRelationship guardianRelationship, String studentPhone, String studentEmail, String note,
                              StudentStatus status, boolean appliedViaApp, StudentSource source, boolean linkedToAccount,
                              List<EnrolmentResponse> enrolments, Instant createdAt, Instant updatedAt) {

    @Override
    public String toString() {
        return "StudentResponse[hidden]";
    }
}
