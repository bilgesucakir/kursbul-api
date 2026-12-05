package com.kursbul.api.dto.location;

import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * Create and full update of a location (doc 15). {@code version} is required on update and ignored on create.
 * The place is mandatory down to the neighbourhood ({@code districtId}, {@code neighborhoodId}; the neighbourhood must belong
 * to the district). {@code addressLine} is optional; {@code showExactAddress=true} (default false) needs it (400 ADDRESS_REQUIRED)
 * and makes label, address and map pin public. {@code latitude} and {@code longitude} are optional (both or neither): without
 * them the centre point of the district is stored and the location has no pin of its own ({@code hasCoordinates} false).
 * {@code showExactAddress=true} needs both (400 COORDINATES_REQUIRED). Given coordinates must be within 60 km of the district
 * centre (400 COORDINATES_OUTSIDE_DISTRICT). {@code accessibility} must answer every feature with true or false
 * (otherwise 400 ACCESSIBILITY_INCOMPLETE). Given coordinates must lie inside Turkey (400 LOCATION_OUTSIDE_TURKEY).
 */
public record LocationRequest(
        Integer version,
        @Size(max = 100) String label,
        @Size(max = 300) @Pattern(regexp = "(?s).*[^ ].*") String addressLine,
        @NotNull Integer districtId,
        @NotNull Integer neighborhoodId,
        Double latitude,
        Double longitude,
        Boolean showExactAddress,
        Boolean primary,
        Map<AccessibilityFeature, Boolean> accessibility,
        @Size(max = 500) String otherAccessibilityText) {
}
