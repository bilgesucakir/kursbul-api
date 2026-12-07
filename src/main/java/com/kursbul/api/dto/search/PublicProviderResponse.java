package com.kursbul.api.dto.search;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.dto.provider.WorkingHoursResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderType;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The public page of a provider (doc 18): profile fields the provider wrote for the public (including its business contact, phone and email, which are public on purpose), where it is, and its
 * published courses (newest first, at most 50). No key people, members or account data; street addresses only when shown on purpose.
 */
public record PublicProviderResponse(
        UUID id,
        String name,
        ProviderType providerType,
        String description,
        ProviderContactResponse contact,
        String website,
        Map<String, String> socialLinks,
        WorkingHoursResponse workingHours,
        String workingHoursText,
        Short ageMin,
        Short ageMax,
        String activitiesText,
        Integer activeAthleteCount,
        Boolean worksWithDisabilities,
        ProviderDisabilityApproach disabilityApproach,
        List<DisabilityType> disabilityTypes,
        String staffExperienceText,
        String disabilityNotes,
        String disabilityOtherText,
        ImageResponse logo,
        ImageResponse cover,
        List<VenueResponse> venues,
        List<PlaceResponse> serviceAreas,
        long publishedCourseCount,
        List<CourseCardResponse> courses) {

    /** A venue: the place (il / ilce / mahalle) always; {@code exact} (label, address, map point) only when the provider turned it on. {@code photos} (doc 25) only then as well: a photo of the building would reveal a hidden venue. */
    public record VenueResponse(PlaceResponse place, ExactVenueResponse exact, boolean primary, Map<AccessibilityFeature, Boolean> accessibility,
                                String otherAccessibilityText, List<PublicTransitStopResponse> transitStops,
                                List<ImageResponse> photos) {
    }
}
