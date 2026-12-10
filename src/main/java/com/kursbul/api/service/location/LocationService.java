package com.kursbul.api.service.location;

import com.kursbul.api.dto.location.LocationRequest;
import com.kursbul.api.dto.location.LocationResponse;
import com.kursbul.api.dto.location.TransitStopRequest;
import com.kursbul.api.dto.location.TransitStopResponse;
import java.util.List;
import java.util.UUID;

/**
 * Locations of a provider and their nearby transit stops (doc 02 "Location", doc 15). Owners (and admins) change them,
 * every member reads them. Every id in a path is looked up together with the provider id, so another provider's
 * location is a 404, never a leak.
 */
public interface LocationService {

    List<LocationResponse> list(UUID providerId);

    LocationResponse get(UUID providerId, UUID locationId);

    LocationResponse create(UUID providerId, LocationRequest req);

    LocationResponse update(UUID providerId, UUID locationId, LocationRequest req);

    /**
     * Deletes the location; its accessibility answers and transit stops go with it (database cascade). A location used by
     * a course that is not archived cannot be deleted (409 LOCATION_IN_USE). Archived courses (history) do not block it:
     * they are detached and become "to be agreed" (course.location_id has no cascade).
     */
    void delete(UUID providerId, UUID locationId);

    List<TransitStopResponse> listStops(UUID providerId, UUID locationId);

    TransitStopResponse addStop(UUID providerId, UUID locationId, TransitStopRequest req);

    /** Replaces all stops of the location with the given list (at most 30, else 409 TRANSIT_STOP_LIMIT_REACHED); the admin route. */
    List<TransitStopResponse> replaceStops(UUID providerId, UUID locationId, List<TransitStopRequest> stops);

    void deleteStop(UUID providerId, UUID locationId, UUID stopId);
}
