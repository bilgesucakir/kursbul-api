package com.kursbul.api.client;

import java.util.List;

/**
 * Transit stops around a point (docs 15). The real implementation is {@link OverpassTransitLookupClient}; tests use a stub.
 * Throws {@link OsmClientException} when the service cannot be reached or answers with an error.
 */
public interface TransitLookupClient {

    /** Named stops within {@code radiusM} metres of the point, one entry per OSM element (the caller groups them). */
    List<TransitCandidate> around(double lat, double lng, int radiusM);
}
