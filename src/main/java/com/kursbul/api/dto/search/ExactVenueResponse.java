package com.kursbul.api.dto.search;

/**
 * The exact venue, shown publicly only when the provider turned on {@code showExactAddress} for that location (Q61):
 * label, street address (may be null) and the point for a map pin. The point is null when the venue has no real pin of its own (an old row, V22). Otherwise the field holding this is null.
 */
public record ExactVenueResponse(String label, String addressLine, Double latitude, Double longitude) {
}
