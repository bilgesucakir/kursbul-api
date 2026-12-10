package com.kursbul.api.dto.application;

import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the provider's application list (doc 19): the fields of {@link ApplicationSummaryResponse} plus the shared "seen"
 * state of the whole provider. {@code providerSeenAt} is the first time any manager opened the application; {@code unseen}
 * is true while that is empty (the "new" badge). Who opened it is not stored and never shown. The applicant's own list does
 * not have these two fields.
 */
public record ProviderApplicationSummaryResponse(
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
        Instant providerSeenAt,
        boolean unseen,
        UUID conversationId) {
}
