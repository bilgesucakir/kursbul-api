package com.kursbul.api.client;

import com.kursbul.api.dto.location.GeocodePrecision;

/**
 * One raw geocoding result. {@code regionCode} is the ISO 3166-2 code of the province OpenStreetMap reports (for example
 * {@code TR-34}), or null when the result has none.
 */
public record GeocodingHit(double lat, double lng, String label, GeocodePrecision precision, String regionCode) {
}
