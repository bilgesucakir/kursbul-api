package com.kursbul.api.dto.search;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import java.util.List;
import java.util.Map;

/**
 * The public page of a course (doc 18): the card fields plus the details. Still no street address, coordinates,
 * contact data or internal fields.
 *
 * @param transitStops the venue's saved transit stops (all confirmed by the provider); empty unless the venue shows its exact address
 * @param photos      the course photos in order (doc 25)
 * @param venuePhotos the venue photos in order; empty unless the venue shows its exact address (a photo of the building would reveal a hidden venue)
 * @param venueAccessibility the provider's answers per accessibility feature of the venue; null when the course has no venue
 */
public record PublicCourseResponse(
        @JsonUnwrapped CourseCardResponse card,
        ProviderContactResponse providerContact,
        String description,
        String adaptationsText,
        Boolean companionAllowed,
        List<DisabilityType> disabilityTypes,
        String disabilityOtherText,
        String healthWarnings,
        boolean healthReportRequired,
        boolean equipmentNeeded,
        Boolean equipmentProvided,
        Boolean equipmentBuy,
        Boolean equipmentRent,
        String equipmentDescription,
        String equipmentCostNote,
        boolean hasOtherFees,
        List<String> otherFees,
        String priceNotes,
        Integer instructorCount,
        String instructorNames,
        Map<AccessibilityFeature, Boolean> venueAccessibility,
        String otherAccessibilityText,
        List<PublicTransitStopResponse> transitStops,
        List<ImageResponse> photos,
        List<ImageResponse> venuePhotos) {
}
