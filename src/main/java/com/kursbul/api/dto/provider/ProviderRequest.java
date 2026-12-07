package com.kursbul.api.dto.provider;

import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Create and full update of a provider (doc 15). Only the fields below are accepted; the owner, the plan, the logo and
 * the ids come from the server. {@code version} is required on update and ignored on create.
 * Monthly summary email: {@code monthlySummaryEmail} is optional; left out (null) it keeps the current value (true on create).
 * Working hours: {@code workingHours} is the structured hours (all 7 days and the public holiday flag, checked in {@code WorkingHoursRules});
 * on update, null or left out keeps the stored hours (like monthlySummaryEmail); only the admin edit clears them. {@code workingHoursText} is the optional free note ("Ek not").
 * Phone and website rules, the disability rules and "key people only for CLUB / SCHOOL" are checked in the service.
 */
public record ProviderRequest(
        Integer version,
        @NotNull ProviderType providerType,
        @NotBlank @Size(max = 150) String name,
        @Size(max = 5000) String description,
        @Size(max = 30) String phone,
        @Email @Size(max = 254) String email,
        @Size(max = 300) String website,
        @Size(max = 10) Map<@Size(max = 30) String, @Size(max = 300) String> socialLinks,
        @Size(max = 300) String workingHoursText,
        @Min(0) @Max(120) Integer ageMin,
        @Min(0) @Max(120) Integer ageMax,
        @Size(max = 2000) String activitiesText,
        @Min(0) @Max(1_000_000) Integer activeAthleteCount,
        Boolean worksWithDisabilities,
        ProviderDisabilityApproach disabilityApproach,
        @Size(max = 10) Set<DisabilityType> disabilityTypes,
        @Size(max = 200) String disabilityOtherText,
        @Size(max = 2000) String staffExperienceText,
        @Size(max = 2000) String disabilityNotes,
        @Size(max = 20) List<@Valid KeyPersonRequest> keyPeople,
        Boolean monthlySummaryEmail,
        WorkingHoursRequest workingHours) {
}
