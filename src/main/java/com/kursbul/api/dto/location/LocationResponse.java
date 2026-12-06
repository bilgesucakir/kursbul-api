package com.kursbul.api.dto.location;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record LocationResponse(
        UUID id,
        int version,
        String label,
        String addressLine,
        boolean showExactAddress,
        int districtId,
        String districtName,
        int cityId,
        String cityName,
        Integer neighborhoodId,
        String neighborhoodName,
        Double latitude,
        Double longitude,
        boolean hasCoordinates,
        boolean primary,
        Map<AccessibilityFeature, Boolean> accessibility,
        String otherAccessibilityText,
        List<TransitStopResponse> transitStops,
        List<ImageResponse> photos,
        Instant createdAt,
        Instant updatedAt) {
}
