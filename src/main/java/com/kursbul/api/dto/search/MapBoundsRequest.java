package com.kursbul.api.dto.search;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;

/**
 * The bounding box of {@code GET /api/v1/courses/map} (doc 18): the part of the map the client shows. All four values
 * together, or none. The size limits are checked by the map service.
 */
public record MapBoundsRequest(
        @DecimalMin("-90") @DecimalMax("90") BigDecimal minLat,
        @DecimalMin("-180") @DecimalMax("180") BigDecimal minLng,
        @DecimalMin("-90") @DecimalMax("90") BigDecimal maxLat,
        @DecimalMin("-180") @DecimalMax("180") BigDecimal maxLng) {

    /** True when at least one value was sent. */
    public boolean any() {
        return minLat != null || minLng != null || maxLat != null || maxLng != null;
    }

    public boolean complete() {
        return minLat != null && minLng != null && maxLat != null && maxLng != null;
    }
}
