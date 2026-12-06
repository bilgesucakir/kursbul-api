package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.application.enums.RejectionReason;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.Instant;
import java.util.UUID;

/**
 * One application for the admin (admin panel 3.6). Every answer of the form <b>except the health data</b> (height, weight, support needs):
 * that is special-category data under KVKK, and the admin never sees it (owner decision A6, 2026-12-06). The record has no field for it,
 * so it cannot leak by mistake; {@code healthWarningsAcknowledged} is the applicant's tick, not health data.
 */
public record AdminApplicationDetail(
        UUID id,
        ApplicationStatus status,
        UUID courseId,
        CourseType courseType,
        String courseName,
        UUID providerId,
        String providerName,
        UUID accountId,
        ApplicationResponse.Applicant applicant,
        ApplicantRelationship relationship,
        ApplicationResponse.Guardian guardian,
        String notes,
        boolean healthWarningsAcknowledged,
        ApplicationResponse.Tryout tryout,
        RejectionReason rejectionReason,
        String rejectionNote,
        String removalNote,
        Instant submittedAt,
        Instant updatedAt,
        Instant firstResponseAt,
        Instant acceptedAt,
        Instant finalStatusAt) {
}
