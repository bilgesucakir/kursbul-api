package com.kursbul.api.dto.search;

import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderType;
import java.util.List;
import java.util.UUID;

/** A provider in the provider search. No contact data, no member data. */
public record ProviderCardResponse(
        UUID id,
        String name,
        ProviderType providerType,
        String shortDescription,
        List<PlaceResponse> places,
        long publishedCourseCount,
        Boolean worksWithDisabilities,
        ProviderDisabilityApproach disabilityApproach) {
}
