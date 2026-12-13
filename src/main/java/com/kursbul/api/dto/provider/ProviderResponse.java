package com.kursbul.api.dto.provider;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.entity.provider.enums.ProviderType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A provider as its managers (and admins) see it. {@code myRole} is the caller's own role (null for an admin who is
 * not a member). {@code logo} is the picture (null when there is none, doc 25; the cover photo was removed 2026-12-13). {@code completeness} says whether the provider may publish courses (step 3).
 */
public record ProviderResponse(
        UUID id,
        int version,
        boolean active,
        boolean monthlySummaryEmail,
        ProviderType providerType,
        String name,
        String description,
        String phone,
        String email,
        String website,
        Map<String, String> socialLinks,
        WorkingHoursResponse workingHours,
        String workingHoursText,
        Integer ageMin,
        Integer ageMax,
        String activitiesText,
        Integer activeAthleteCount,
        Boolean worksWithDisabilities,
        ProviderDisabilityApproach disabilityApproach,
        List<DisabilityType> disabilityTypes,
        String disabilityOtherText,
        String staffExperienceText,
        String disabilityNotes,
        List<KeyPersonResponse> keyPeople,
        String planCode,
        ImageResponse logo,
        ProviderMemberRole myRole,
        Completeness completeness,
        Instant createdAt,
        Instant updatedAt) {

    /** {@code missing} holds machine-readable codes, for example PRIMARY_LOCATION. Empty when complete. */
    public record Completeness(boolean complete, List<String> missing) {
    }
}
