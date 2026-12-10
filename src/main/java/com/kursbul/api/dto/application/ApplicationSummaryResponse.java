package com.kursbul.api.dto.application;

import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.Instant;
import java.util.UUID;

/** A row of a list (Başvurularım, the provider's inbox). No health data, no tryout details, no contact data. */
public record ApplicationSummaryResponse(
        UUID id,
        Integer version,
        ApplicationStatus status,
        UUID courseId,
        CourseType courseType,
        String courseName,
        String providerName,
        String applicantFirstName,
        String applicantLastName,
        int applicantAge,
        Short applicantGrade,
        ApplicantRelationship relationship,
        Instant submittedAt,
        Instant updatedAt,
        UUID conversationId) {
}
