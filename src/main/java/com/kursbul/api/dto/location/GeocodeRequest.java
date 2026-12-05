package com.kursbul.api.dto.location;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Address to pin suggestions (doc 15). The district and the province come from the neighbourhood (400
 * {@code UNKNOWN_NEIGHBORHOOD} when it does not exist). Nothing is saved.
 */
public record GeocodeRequest(
        @NotBlank @Size(max = 300) String addressLine,
        @NotNull Integer neighborhoodId) {
}
