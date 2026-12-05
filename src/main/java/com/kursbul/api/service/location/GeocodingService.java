package com.kursbul.api.service.location;

import com.kursbul.api.dto.location.GeocodeRequest;
import com.kursbul.api.dto.location.GeocodeResponse;
import java.util.UUID;

/**
 * Address to pin suggestions for the venue form (docs 02, 15). Suggestions only: nothing is saved, the final coordinates travel
 * with the normal location create / update. Owners and admins only (the same people who may save a location).
 */
public interface GeocodingService {

    /**
     * Up to 5 candidates for the address, kept only when they lie in the chosen province. Errors: 400 UNKNOWN_NEIGHBORHOOD,
     * 429 (per-account limit), 503 GEOCODER_BUSY (app-wide throttle), 502 GEOCODER_UNAVAILABLE.
     */
    GeocodeResponse geocode(UUID providerId, GeocodeRequest req);
}
