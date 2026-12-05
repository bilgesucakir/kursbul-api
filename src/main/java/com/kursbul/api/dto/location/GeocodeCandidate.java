package com.kursbul.api.dto.location;

/** One suggested pin: the provider checks it on a map and drags it to the right spot. */
public record GeocodeCandidate(double lat, double lng, String label, GeocodePrecision precision) {
}
