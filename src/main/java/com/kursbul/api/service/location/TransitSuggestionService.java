package com.kursbul.api.service.location;

import com.kursbul.api.dto.location.TransitSuggestionsResponse;
import java.util.UUID;

/**
 * Nearby transit stops of a venue, suggested from OpenStreetMap (docs 02, 15). Suggestions only: the provider keeps the ones it
 * ticks through the add-transit-stop route. Owners and admins only.
 */
public interface TransitSuggestionService {

    /**
     * Stops around the location's pin, nearest first. Errors: 404 LOCATION_NOT_FOUND, 409 COORDINATES_REQUIRED (the venue has
     * no pin of its own), 429, 503 TRANSIT_LOOKUP_BUSY, 502 TRANSIT_LOOKUP_UNAVAILABLE.
     */
    TransitSuggestionsResponse suggest(UUID providerId, UUID locationId);
}
