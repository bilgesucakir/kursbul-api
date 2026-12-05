package com.kursbul.api.dto.reference;

/** A district (ilce). {@code centroid} is null when the district has none. */
public record DistrictResponse(Integer id, String slug, String name, Centroid centroid) {

    public record Centroid(double lat, double lon) {
    }
}
