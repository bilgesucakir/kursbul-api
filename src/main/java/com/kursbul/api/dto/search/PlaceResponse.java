package com.kursbul.api.dto.search;

/** A place at neighbourhood level at most. Never a street address and never coordinates. */
public record PlaceResponse(Integer cityId, String cityName, Integer districtId, String districtName, String neighborhoodName) {
}
