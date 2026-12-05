package com.kursbul.api.dto.search;

/**
 * The exact venue, shown publicly only when the provider turned on {@code showExactAddress} for that location (Q61):
 * label, street address (may be null) and the point for a map pin. Otherwise the field holding this is null.
 */
public record ExactVenueResponse(String label, String addressLine, double latitude, double longitude) {
}
