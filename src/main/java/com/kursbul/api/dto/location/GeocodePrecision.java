package com.kursbul.api.dto.location;

/** How exact a geocoding suggestion is, from the OpenStreetMap result type. */
public enum GeocodePrecision {
    HOUSE,
    STREET,
    NEIGHBORHOOD,
    DISTRICT
}
