package com.kursbul.api.dto.reference;

/** A city (il). Sorted by plate code. */
public record CityResponse(Integer id, String slug, String name, Short plateCode) {
}
