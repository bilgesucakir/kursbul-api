package com.kursbul.api.dto.application;

import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.application.enums.RejectionReason;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One application with its full form data: the applicant's own view and the provider's detail view (doc 19). It never
 * holds the account's email or id. {@code tryout} is set for the applicant only while the status is TRYOUT_PENDING;
 * the provider always sees it once set. {@code acceptedAt} is when the provider accepted it (null before). {@code health} is decrypted for these two views only. {@code firstResponseAt}
 * is filled in the provider view only. {@code history} is every status the application went through with its time, newest first. {@code courseId} and {@code courseType} are null when the course is gone.
 */
public record ApplicationResponse(
        UUID id,
        Integer version,
        ApplicationStatus status,
        UUID courseId,
        CourseType courseType,
        String courseName,
        UUID providerId,
        String providerName,
        Applicant applicant,
        ApplicantRelationship relationship,
        Guardian guardian,
        String notes,
        boolean healthWarningsAcknowledged,
        Health health,
        Tryout tryout,
        RejectionReason rejectionReason,
        String rejectionNote,
        String removalNote,
        Instant submittedAt,
        Instant updatedAt,
        Instant firstResponseAt,
        Instant acceptedAt,
        Instant finalStatusAt,
        UUID conversationId,
        List<Step> history) {

    public record Applicant(String firstName, String lastName, LocalDate birthDate, int age, Gender gender, String phone, Short grade) {
    }

    public record Guardian(String firstName, String lastName, String phone, GuardianRelationship relationship) {
    }

    public record Health(Short heightCm, BigDecimal weightKg, boolean hasSupportNeeds, String supportNeedsText) {
    }

    public record Tryout(Instant at, String place, String notes) {
    }

    /** One step of the application (doc 19 `history`): the status it moved to and when. The list is newest first. */
    public record Step(ApplicationStatus status, Instant at) {
    }
}
